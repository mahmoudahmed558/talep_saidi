package com.elsaidi.TalebSaidi.assessment.infrastructure.extraction;

import com.elsaidi.TalebSaidi.assessment.application.extraction.ExtractedQuestionDraft;
import com.elsaidi.TalebSaidi.assessment.application.extraction.ExtractionRequest;
import com.elsaidi.TalebSaidi.assessment.application.extraction.ExtractionResult;
import com.elsaidi.TalebSaidi.assessment.application.extraction.ExtractionSourceFile;
import com.elsaidi.TalebSaidi.assessment.application.extraction.QuestionExtractionProvider;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionType;
import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Infrastructure adapter implementing {@link QuestionExtractionProvider}:
 * <ul>
 *   <li>Validates image resolution/sharpness/skew and PDF page budgets via {@link DocumentMediaInspector}.</li>
 *   <li>Uses an external OpenAI/Gemini-compatible multimodal Vision endpoint when {@code vision-api-key}
 *       is configured (transmitting ONLY raw question sheet media + strict JSON instructions, zero PII).</li>
 *   <li>Extracts embedded PDF text streams natively and parses pasted Arabic/math text via
 *       {@link StructuredQuestionTextParser}, guaranteeing a reliable workflow even when AI is offline.</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ConfigurableQuestionExtractionProvider implements QuestionExtractionProvider {

    private static final String VISION_SYSTEM_PROMPT = """
            أنت محرك استخراج أسئلة تعليمية دقيق لمنصة تعليمية عربية.
            استخرج الأسئلة كما وردت حرفيًا في الصورة أو المستند بصيغة JSON فقط وفق الهيكل التالي:
            {"items":[{"stem":"...","choices":["..."],"questionType":"MCQ_SINGLE|MCQ_MULTI|TRUE_FALSE|ESSAY","suggestedCorrectIndices":[0] أو null,"explanation":null,"pageNumber":1,"confidence":0.85,"containsMathOrEquation":false,"warnings":[]}]}
            قواعد صارمة لا استثناء فيها:
            1. إذا لم تكن الإجابة الصحيحة محددة بعلامة صريحة وواضحة في الورقة، اجعل suggestedCorrectIndices = null تمامًا ولا تخمّن أو تخترع إجابة أبدًا.
            2. عند وجود معادلة رياضية أو فيزيائية أو كيميائية أو نص غير واضح، اجعل containsMathOrEquation = true وأضف تحذيرًا عربيًا يطلب المراجعة البشرية.
            """;

    private final AppProperties appProperties;
    private final DocumentMediaInspector mediaInspector;
    private final StructuredQuestionTextParser textParser;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    public boolean isVisionConfigured() {
        AppProperties.QuestionImportProperties props = appProperties.getQuestionImport();
        String mode = props.getProvider() != null ? props.getProvider().trim().toLowerCase(Locale.ROOT) : "auto";
        if ("disabled".equals(mode) || "text-only".equals(mode)) {
            return false;
        }
        return props.getVisionApiKey() != null && !props.getVisionApiKey().isBlank()
                && props.getVisionEndpointUrl() != null && !props.getVisionEndpointUrl().isBlank();
    }

    @Override
    public ExtractionResult extract(ExtractionRequest request) {
        AppProperties.QuestionImportProperties props = appProperties.getQuestionImport();
        List<ExtractionSourceFile> files = request.files() != null ? request.files() : List.of();
        boolean hasRawText = request.rawText() != null && !request.rawText().isBlank();
        boolean visionReady = isVisionConfigured();

        List<String> globalWarnings = new ArrayList<>();
        List<ExtractedQuestionDraft> allItems = new ArrayList<>();
        List<ExtractionSourceFile> filesRequiringVision = new ArrayList<>();
        Map<String, DocumentMediaInspector.ImageQualityAssessment> imageAssessments = new LinkedHashMap<>();

        int totalPages = 0;

        // 1. Inspect every uploaded file in-memory (enforce PDF page limits & evaluate image sharpness/resolution)
        for (ExtractionSourceFile file : files) {
            if ("application/pdf".equals(file.verifiedMimeType())) {
                DocumentMediaInspector.PdfInspectionResult pdf = mediaInspector.inspectPdf(
                        file.bytes(),
                        Math.max(1, props.getMaxPdfPages()) - totalPages
                );
                totalPages += pdf.pageCount();
                if (!pdf.pageTexts().isEmpty()) {
                    for (int pIdx = 0; pIdx < pdf.pageTexts().size(); pIdx++) {
                        List<ExtractedQuestionDraft> pageDrafts = textParser.parseText(
                                pdf.pageTexts().get(pIdx),
                                pIdx + 1,
                                file.sanitizedFileName(),
                                request.preferredQuestionType(),
                                allItems.size(),
                                List.of(),
                                null
                        );
                        allItems.addAll(pageDrafts);
                    }
                } else {
                    filesRequiringVision.add(file);
                }
            } else {
                totalPages += 1;
                DocumentMediaInspector.ImageQualityAssessment qa = mediaInspector.inspectImage(file.bytes());
                imageAssessments.put(file.sanitizedFileName(), qa);
                globalWarnings.addAll(qa.warnings());
                filesRequiringVision.add(file);
            }
        }

        boolean fallbackUsed = false;
        String providerUsed = "STRUCTURED_TEXT_FALLBACK";

        // 2. Process images / scanned PDFs via Vision provider if configured
        if (!filesRequiringVision.isEmpty()) {
            if (visionReady) {
                try {
                    List<ExtractedQuestionDraft> visionItems = invokeExternalVisionProvider(
                            filesRequiringVision,
                            imageAssessments,
                            request.preferredQuestionType(),
                            allItems.size()
                    );
                    allItems.addAll(visionItems);
                    providerUsed = "VISION_AI";
                } catch (BusinessException ex) {
                    if (hasRawText || !allItems.isEmpty()) {
                        fallbackUsed = true;
                        providerUsed = "VISION_UNAVAILABLE_FALLBACK";
                        globalWarnings.add("تعذر الاتصال بمزود الرؤية الذكية حاليًا؛ تم استخدام الاستخراج النصي الاحتياطي تلقائيًا.");
                    } else {
                        throw ex;
                    }
                }
            } else {
                if (hasRawText || !allItems.isEmpty()) {
                    fallbackUsed = true;
                    providerUsed = "VISION_UNAVAILABLE_FALLBACK";
                    globalWarnings.add("مفتاح الرؤية الذكية غير مفعّل في هذه البيئة؛ تم تحليل النص المُلصق مع فحص جودة الصور المرفقة.");
                } else {
                    throw new BusinessException(
                            ErrorCode.QUESTION_EXTRACTION_UNAVAILABLE,
                            "مزود الرؤية الذكية للصور والملفات الممسوحة غير مفعّل حاليًا؛ استخدم تبويب «لصق نص مهيكل» أو ارفع ملف PDF نصي."
                    );
                }
            }
        } else if (!files.isEmpty() && !allItems.isEmpty()) {
            providerUsed = "PDF_TEXT_STREAM";
        }

        // 3. Parse rawText if provided
        if (hasRawText) {
            List<String> inheritedImageWarnings = imageAssessments.values().stream()
                    .flatMap(qa -> qa.warnings().stream())
                    .distinct()
                    .toList();
            Double minConfidenceCap = imageAssessments.values().stream()
                    .map(DocumentMediaInspector.ImageQualityAssessment::confidenceCap)
                    .min(Double::compareTo)
                    .orElse(null);

            List<ExtractedQuestionDraft> textItems = textParser.parseText(
                    request.rawText(),
                    files.isEmpty() ? 1 : totalPages,
                    files.size() == 1 ? files.getFirst().sanitizedFileName() : "نص مُلصق",
                    request.preferredQuestionType(),
                    allItems.size(),
                    inheritedImageWarnings,
                    minConfidenceCap
            );
            allItems.addAll(textItems);
        }

        if (allItems.size() > request.maxQuestions()) {
            throw new BusinessException(
                    ErrorCode.QUESTION_EXTRACTION_LIMIT_EXCEEDED,
                    "Extracted questions (" + allItems.size() + ") exceed maximum allowed (" + request.maxQuestions() + ")");
        }

        // Deduplicate global warnings cleanly
        List<String> dedupedWarnings = new ArrayList<>(new LinkedHashSet<>(globalWarnings));

        return new ExtractionResult(
                providerUsed,
                visionReady,
                fallbackUsed,
                files.size(),
                Math.max(totalPages, hasRawText ? 1 : 0),
                List.copyOf(dedupedWarnings),
                List.copyOf(allItems)
        );
    }

    private List<ExtractedQuestionDraft> invokeExternalVisionProvider(
            List<ExtractionSourceFile> visionFiles,
            Map<String, DocumentMediaInspector.ImageQualityAssessment> imageAssessments,
            QuestionType preferredType,
            int startIndex) {
        AppProperties.QuestionImportProperties props = appProperties.getQuestionImport();
        try {
            HttpClient client = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofMillis(Math.max(500, props.getConnectTimeoutMs())))
                    .build();

            List<Map<String, Object>> userContent = new ArrayList<>();
            userContent.add(Map.of(
                    "type", "text",
                    "text", "استخرج جميع الأسئلة من الصفحات المرفقة دون تخمين أي إجابة غير معلّمة صراحة."
            ));

            for (ExtractionSourceFile vf : visionFiles) {
                String b64 = Base64.getEncoder().encodeToString(vf.bytes());
                String dataUri = "data:" + vf.verifiedMimeType() + ";base64," + b64;
                userContent.add(Map.of(
                        "type", "image_url",
                        "image_url", Map.of("url", dataUri)
                ));
            }

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("model", props.getVisionModel());
            payload.put("temperature", 0.0);
            payload.put("response_format", Map.of("type", "json_object"));
            payload.put("messages", List.of(
                    Map.of("role", "system", "content", VISION_SYSTEM_PROMPT),
                    Map.of("role", "user", "content", userContent)
            ));

            String bodyJson = objectMapper.writeValueAsString(payload);
            HttpRequest httpRequest = HttpRequest.newBuilder()
                    .uri(URI.create(props.getVisionEndpointUrl()))
                    .timeout(Duration.ofMillis(Math.max(1000, props.getReadTimeoutMs())))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + props.getVisionApiKey())
                    .POST(HttpRequest.BodyPublishers.ofString(bodyJson, StandardCharsets.UTF_8))
                    .build();

            HttpResponse<String> response = client.send(httpRequest, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                log.warn("ASSESSMENT_EVENT=VISION_PROVIDER_HTTP_ERROR status={}", response.statusCode());
                throw new BusinessException(
                        ErrorCode.QUESTION_EXTRACTION_UNAVAILABLE,
                        "Vision extraction provider returned HTTP " + response.statusCode()
                );
            }

            return parseVisionJsonResponse(
                    response.body(),
                    visionFiles,
                    imageAssessments,
                    preferredType,
                    startIndex
            );
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            log.warn("ASSESSMENT_EVENT=VISION_PROVIDER_CALL_FAILED reason={}", ex.getClass().getSimpleName());
            throw new BusinessException(
                    ErrorCode.QUESTION_EXTRACTION_UNAVAILABLE,
                    "Vision extraction provider is unreachable or timed out"
            );
        }
    }

    private List<ExtractedQuestionDraft> parseVisionJsonResponse(
            String rawResponseBody,
            List<ExtractionSourceFile> visionFiles,
            Map<String, DocumentMediaInspector.ImageQualityAssessment> imageAssessments,
            QuestionType preferredType,
            int startIndex) throws Exception {
        JsonNode root = objectMapper.readTree(rawResponseBody);
        JsonNode itemsNode = root.path("items");
        if (itemsNode.isMissingNode() || !itemsNode.isArray()) {
            String contentText = root.path("choices").path(0).path("message").path("content").asText("");
            String cleaned = stripMarkdownCodeFences(contentText);
            JsonNode inner = objectMapper.readTree(cleaned);
            itemsNode = inner.isArray() ? inner : inner.path("items");
        }
        if (itemsNode == null || !itemsNode.isArray()) {
            throw new BusinessException(
                    ErrorCode.QUESTION_EXTRACTION_UNAVAILABLE,
                    "Vision extraction provider returned an unexpected schema"
            );
        }

        List<String> sharedQualityWarnings = imageAssessments.values().stream()
                .flatMap(qa -> qa.warnings().stream())
                .distinct()
                .toList();
        double minQualityCap = imageAssessments.values().stream()
                .map(DocumentMediaInspector.ImageQualityAssessment::confidenceCap)
                .min(Double::compareTo)
                .orElse(0.95);
        String defaultFileName = visionFiles.isEmpty() ? "صورة مرفوعة" : visionFiles.getFirst().sanitizedFileName();

        List<ExtractedQuestionDraft> parsed = new ArrayList<>();
        int idx = startIndex;
        for (JsonNode item : itemsNode) {
            String stem = item.path("stem").asText("").trim();
            if (stem.isEmpty()) {
                continue;
            }

            List<String> choices = new ArrayList<>();
            if (item.path("choices").isArray()) {
                for (JsonNode c : item.path("choices")) {
                    String ct = c.asText("").trim();
                    if (!ct.isEmpty()) {
                        choices.add(ct);
                    }
                }
            }

            QuestionType qType = parseQuestionTypeSafely(item.path("questionType").asText(null), choices, preferredType);
            if (qType == QuestionType.ESSAY) {
                choices.clear();
            }

            List<Integer> suggestedIndices = null;
            JsonNode indicesNode = item.get("suggestedCorrectIndices");
            if (qType != QuestionType.ESSAY && indicesNode != null && indicesNode.isArray() && !indicesNode.isEmpty()) {
                Set<Integer> valid = new LinkedHashSet<>();
                for (JsonNode n : indicesNode) {
                    if (n.isInt()) {
                        int v = n.asInt();
                        if (v >= 0 && v < choices.size()) {
                            valid.add(v);
                        }
                    }
                }
                if (!valid.isEmpty()) {
                    suggestedIndices = new ArrayList<>(valid);
                }
            }

            String explanation = item.hasNonNull("explanation") && !item.path("explanation").asText().isBlank()
                    ? item.path("explanation").asText().trim()
                    : null;
            int pageNo = item.path("pageNumber").asInt(1);
            String srcName = item.hasNonNull("sourceFileName") && !item.path("sourceFileName").asText().isBlank()
                    ? item.path("sourceFileName").asText().trim()
                    : defaultFileName;

            boolean hasMath = item.path("containsMathOrEquation").asBoolean(false)
                    || StructuredQuestionTextParser.containsMathOrScientificNotation(stem, choices);

            Set<String> warnings = new LinkedHashSet<>(sharedQualityWarnings);
            if (item.path("warnings").isArray()) {
                for (JsonNode w : item.path("warnings")) {
                    String wt = w.asText("").trim();
                    if (!wt.isEmpty()) {
                        warnings.add(wt);
                    }
                }
            }
            if (qType != QuestionType.ESSAY && suggestedIndices == null) {
                warnings.add(StructuredQuestionTextParser.WARNING_MISSING_ANSWER);
            }
            if (hasMath) {
                warnings.add(StructuredQuestionTextParser.WARNING_MATH_EQUATION);
            }

            double rawConfidence = item.path("confidence").asDouble(0.85);
            double boundedConfidence = Math.max(0.0, Math.min(1.0, Math.min(rawConfidence, minQualityCap)));
            if (hasMath) {
                boundedConfidence = Math.min(boundedConfidence, 0.72);
            }

            String suggestedAnswerText = null;
            if (suggestedIndices != null) {
                suggestedAnswerText = suggestedIndices.stream()
                        .map(choices::get)
                        .reduce((a, b) -> a + " ، " + b)
                        .orElse(null);
            }

            boolean requiresReview = boundedConfidence < 0.80
                    || hasMath
                    || (qType != QuestionType.ESSAY && suggestedIndices == null)
                    || !sharedQualityWarnings.isEmpty();

            parsed.add(new ExtractedQuestionDraft(
                    idx++,
                    stem,
                    List.copyOf(choices),
                    qType,
                    suggestedIndices != null ? List.copyOf(suggestedIndices) : null,
                    suggestedAnswerText,
                    explanation,
                    pageNo,
                    srcName,
                    Math.round(boundedConfidence * 100.0) / 100.0,
                    hasMath,
                    requiresReview,
                    List.copyOf(warnings)
            ));
        }
        return parsed;
    }

    private static QuestionType parseQuestionTypeSafely(
            String rawType,
            List<String> choices,
            QuestionType preferredType) {
        if (choices.isEmpty()) {
            return QuestionType.ESSAY;
        }
        if (rawType != null && !rawType.isBlank()) {
            try {
                QuestionType parsed = QuestionType.valueOf(rawType.trim().toUpperCase(Locale.ROOT));
                if (parsed == QuestionType.ESSAY && !choices.isEmpty()) {
                    return QuestionType.MCQ_SINGLE;
                }
                return parsed;
            } catch (IllegalArgumentException ignored) {
                // Fall through to deterministic inference
            }
        }
        return preferredType != null && preferredType != QuestionType.ESSAY
                ? preferredType
                : (choices.size() == 2 ? QuestionType.TRUE_FALSE : QuestionType.MCQ_SINGLE);
    }

    private static String stripMarkdownCodeFences(String raw) {
        String trimmed = raw.trim();
        if (trimmed.startsWith("```")) {
            int firstNewline = trimmed.indexOf('\n');
            if (firstNewline > 0) {
                trimmed = trimmed.substring(firstNewline + 1);
            }
            if (trimmed.endsWith("```")) {
                trimmed = trimmed.substring(0, trimmed.length() - 3);
            }
        }
        return trimmed.trim();
    }
}
