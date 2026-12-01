package com.elsaidi.TalebSaidi.assessment.application.extraction;

import com.elsaidi.TalebSaidi.assessment.domain.QuestionType;
import com.elsaidi.TalebSaidi.common.audit.AuditTrailPublisher;
import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.common.security.StaffPermission;
import com.elsaidi.TalebSaidi.common.security.TeacherScope;
import com.elsaidi.TalebSaidi.common.security.TenantDatabaseSessionHelper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Application service orchestrating safe, bounded, tenant-scoped question extraction into
 * the Staging Review workspace without writing any question to the database (Wave 06 — ISS-06).
 *
 * <p><strong>Privacy & Security Guarantees:</strong>
 * <ul>
 *   <li>Requires {@link StaffPermission#QUESTION_WRITE} in the caller's teacher space.</li>
 *   <li>Enforces per-teacher hourly rate limiting via {@link RateLimitStore}.</li>
 *   <li>Validates file count, total byte budget, magic-byte file headers (JPEG/PNG/WebP/PDF only;
 *       SVG/HTML/executables rejected), PDF page count, and max extracted questions.</li>
 *   <li>Operates purely in memory on bounded buffers — zero temporary files are written to disk.</li>
 *   <li>Never transmits student PII or teacher account identifiers to any external provider.</li>
 * </ul>
 * </p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class QuestionExtractionService {

    public static final List<String> SUPPORTED_MIME_TYPES = List.of(
            "image/jpeg",
            "image/png",
            "image/webp",
            "application/pdf"
    );

    public record RawUploadPart(
            String originalFilename,
            String declaredContentType,
            long sizeBytes,
            byte[] bytes
    ) {
    }

    private final QuestionExtractionProvider extractionProvider;
    private final TeacherScope teacherScope;
    private final TenantDatabaseSessionHelper tenantDbSessionHelper;
    private final RateLimitStore rateLimitStore;
    private final AuditTrailPublisher auditTrailPublisher;
    private final AppProperties appProperties;

    @Transactional(readOnly = true)
    public ExtractionCapabilitiesView getCapabilities() {
        teacherScope.requirePermission(StaffPermission.QUESTION_WRITE);
        AppProperties.QuestionImportProperties props = appProperties.getQuestionImport();
        return new ExtractionCapabilitiesView(
                extractionProvider.isVisionConfigured(),
                true,
                true,
                props.getMaxFiles(),
                props.getMaxTotalBytes(),
                props.getMaxPdfPages(),
                props.getMaxQuestionsPerBatch(),
                props.getExtractionsPerTeacherPerHour(),
                SUPPORTED_MIME_TYPES
        );
    }

    @Transactional
    public ExtractionResult extractToStaging(
            List<RawUploadPart> uploadedParts,
            String rawText,
            QuestionType preferredType) {
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.QUESTION_WRITE);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        AppProperties.QuestionImportProperties props = appProperties.getQuestionImport();

        if (appProperties.getRateLimit().isEnabled()) {
            RateLimitStore.RateLimitDecision decision = rateLimitStore.tryConsume(
                    "qextract:teacher:" + effectiveTeacherId,
                    Math.max(1, props.getExtractionsPerTeacherPerHour()),
                    Duration.ofHours(1)
            );
            if (!decision.allowed()) {
                throw new BusinessException(
                        ErrorCode.RATE_LIMIT_EXCEEDED,
                        "Hourly smart question extraction limit reached. Please wait before starting another scan");
            }
        }

        List<RawUploadPart> nonEmptyParts = uploadedParts == null
                ? List.of()
                : uploadedParts.stream()
                        .filter(p -> p != null && (p.sizeBytes() > 0 || (p.bytes() != null && p.bytes().length > 0)))
                        .toList();

        boolean hasRawText = rawText != null && !rawText.isBlank();
        if (nonEmptyParts.isEmpty() && !hasRawText) {
            throw new BusinessException(
                    ErrorCode.QUESTION_EXTRACTION_INVALID_INPUT,
                    "Provide at least one image/PDF file or non-empty structured question text");
        }

        if (nonEmptyParts.size() > props.getMaxFiles()) {
            throw new BusinessException(
                    ErrorCode.QUESTION_EXTRACTION_LIMIT_EXCEEDED,
                    "Uploaded file count (" + nonEmptyParts.size() + ") exceeds maximum allowed (" + props.getMaxFiles() + ")");
        }

        if (hasRawText && rawText.length() > 250_000) {
            throw new BusinessException(
                    ErrorCode.QUESTION_EXTRACTION_LIMIT_EXCEEDED,
                    "Pasted text exceeds maximum allowed length (250,000 characters)");
        }

        long totalBytes = 0L;
        List<ExtractionSourceFile> validatedFiles = new ArrayList<>(nonEmptyParts.size());
        for (int i = 0; i < nonEmptyParts.size(); i++) {
            RawUploadPart part = nonEmptyParts.get(i);
            byte[] data = part.bytes() != null ? part.bytes() : new byte[0];
            long byteLen = Math.max(part.sizeBytes(), data.length);
            totalBytes += byteLen;
            if (totalBytes > props.getMaxTotalBytes()) {
                throw new BusinessException(
                        ErrorCode.QUESTION_EXTRACTION_LIMIT_EXCEEDED,
                        "Total upload size exceeds maximum allowed (" + props.getMaxTotalBytes() + " bytes)");
            }
            if (data.length == 0) {
                throw new BusinessException(ErrorCode.QUESTION_EXTRACTION_INVALID_INPUT, "Uploaded file must not be empty");
            }

            String verifiedMime = verifyMagicBytesAndContentType(data, part.declaredContentType());
            String safeName = sanitizeFileName(part.originalFilename(), i + 1, verifiedMime);
            validatedFiles.add(new ExtractionSourceFile(safeName, verifiedMime, data));
        }

        ExtractionResult result = extractionProvider.extract(new ExtractionRequest(
                validatedFiles,
                hasRawText ? rawText : null,
                preferredType,
                Math.max(1, props.getMaxQuestionsPerBatch())
        ));

        if (result.items().size() > props.getMaxQuestionsPerBatch()) {
            throw new BusinessException(
                    ErrorCode.QUESTION_EXTRACTION_LIMIT_EXCEEDED,
                    "Extracted question count (" + result.items().size()
                            + ") exceeds maximum allowed per batch (" + props.getMaxQuestionsPerBatch() + ")");
        }

        Map<String, Object> auditMeta = new LinkedHashMap<>();
        auditMeta.put("teacherId", effectiveTeacherId.toString());
        auditMeta.put("providerUsed", result.providerUsed());
        auditMeta.put("fallbackUsed", result.fallbackUsed());
        auditMeta.put("processedFiles", result.processedFiles());
        auditMeta.put("totalPagesInspected", result.totalPagesInspected());
        auditMeta.put("extractedCount", result.items().size());
        auditTrailPublisher.publish(
                "QUESTIONS_EXTRACTED_TO_STAGING",
                "QUESTION_EXTRACTION",
                effectiveTeacherId.toString(),
                auditMeta
        );
        log.info("ASSESSMENT_EVENT=QUESTIONS_EXTRACTED_TO_STAGING teacherId={} provider={} files={} pages={} extracted={}",
                effectiveTeacherId, result.providerUsed(), result.processedFiles(), result.totalPagesInspected(), result.items().size());

        return result;
    }

    static String verifyMagicBytesAndContentType(byte[] data, String declaredContentType) {
        if (declaredContentType != null) {
            String lowerDeclared = declaredContentType.trim().toLowerCase(Locale.ROOT);
            if (lowerDeclared.contains("svg") || lowerDeclared.contains("html") || lowerDeclared.contains("xml")) {
                throw new BusinessException(
                        ErrorCode.ATTACHMENT_MIME_SPOOFED,
                        "SVG, XML, and HTML uploads are strictly prohibited");
            }
        }

        String detectedMime = detectMagicMime(data);
        if (detectedMime == null) {
            throw new BusinessException(
                    ErrorCode.ATTACHMENT_MIME_SPOOFED,
                    "File magic bytes do not match any supported format (JPEG, PNG, WebP, or PDF)");
        }

        if (declaredContentType != null && !declaredContentType.isBlank()) {
            String cleanDeclared = declaredContentType.split(";")[0].trim().toLowerCase(Locale.ROOT);
            if (!cleanDeclared.equals("application/octet-stream")) {
                boolean declaredPdf = cleanDeclared.equals("application/pdf");
                boolean detectedPdf = detectedMime.equals("application/pdf");
                boolean declaredImage = cleanDeclared.startsWith("image/");
                boolean detectedImage = detectedMime.startsWith("image/");
                if ((declaredPdf != detectedPdf) || (declaredImage != detectedImage)) {
                    throw new BusinessException(
                            ErrorCode.ATTACHMENT_MIME_SPOOFED,
                            "Declared MIME type conflicts with actual file magic bytes");
                }
            }
        }

        return detectedMime;
    }

    private static String detectMagicMime(byte[] b) {
        if (b.length >= 3
                && (b[0] & 0xFF) == 0xFF
                && (b[1] & 0xFF) == 0xD8
                && (b[2] & 0xFF) == 0xFF) {
            return "image/jpeg";
        }
        if (b.length >= 8
                && (b[0] & 0xFF) == 0x89
                && b[1] == 0x50
                && b[2] == 0x4E
                && b[3] == 0x47
                && b[4] == 0x0D
                && b[5] == 0x0A
                && b[6] == 0x1A
                && b[7] == 0x0A) {
            return "image/png";
        }
        if (b.length >= 12
                && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') {
            return "image/webp";
        }
        if (b.length >= 5) {
            String head = new String(b, 0, 5, StandardCharsets.US_ASCII);
            if ("%PDF-".equals(head)) {
                return "application/pdf";
            }
        }
        return null;
    }

    private static String sanitizeFileName(String rawName, int ordinal, String mimeType) {
        String ext = switch (mimeType) {
            case "application/pdf" -> ".pdf";
            case "image/png" -> ".png";
            case "image/webp" -> ".webp";
            default -> ".jpg";
        };
        if (rawName == null || rawName.isBlank()) {
            return "page-" + ordinal + ext;
        }
        String leaf = rawName.replace('\\', '/');
        int slash = leaf.lastIndexOf('/');
        if (slash >= 0) {
            leaf = leaf.substring(slash + 1);
        }
        String cleaned = leaf.replaceAll("[^\\p{L}\\p{N}._-]", "_").trim();
        if (cleaned.isBlank()) {
            return "page-" + ordinal + ext;
        }
        return cleaned.length() > 80 ? cleaned.substring(0, 80) : cleaned;
    }
}
