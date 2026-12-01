package com.elsaidi.TalebSaidi.assessment.infrastructure.extraction;

import com.elsaidi.TalebSaidi.assessment.application.extraction.ExtractedQuestionDraft;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionType;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic Arabic + English + Math structured question parser supporting single/multi-question
 * sheets, True/False, Essay, inline/multi-line choices, explicit answer keys, and scientific equation
 * detection without ever inventing missing answer keys (Wave 06 — ISS-06).
 */
@Component
public class StructuredQuestionTextParser {

    public static final String WARNING_MISSING_ANSWER =
            "لم تظهر الإجابة الصحيحة بوضوح في الورقة — يلزم تحديد الإجابة الصحيحة يدويًا قبل الحفظ";
    public static final String WARNING_MATH_EQUATION =
            "يحتوي السؤال على رموز أو معادلات رياضية/علمية — يُرجى مراجعة الرموز والصياغة يدويًا";

    private static final Pattern QUESTION_HEADER_PATTERN = Pattern.compile(
            "^\\s*(?:(?:س|سؤال|السؤال)\\s*[0-9٠-٩]+\\s*[:.\\-\\)]?|(?:Q|Question)\\s*\\d+\\s*[:.\\-\\)]?|[0-9٠-٩]{1,3}\\s*[.\\-\\):])\\s*(.+)$",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );

    private static final Pattern OPTION_LINE_PATTERN = Pattern.compile(
            "^\\s*(\\*\\s*)?(?:\\(\\s*([أابجدهوA-Fa-f1-6١-٦]|هـ)\\s*\\)|([أابجدهوA-Fa-f]|هـ)\\s*[\\)\\-.\\:])\\s*(.+?)\\s*$"
    );

    private static final Pattern INLINE_OPTIONS_SPLIT_PATTERN = Pattern.compile(
            "(?=\\s+(?:\\(\\s*(?:[أابجدهوA-Fa-f]|هـ)\\s*\\)|(?:[أابجدهوA-Fa-f]|هـ)\\s*[\\)\\-.]))"
    );

    private static final Pattern ANSWER_LINE_PATTERN = Pattern.compile(
            "^\\s*(?:الإجابة\\s*الصحيحة|الاجابة\\s*الصحيحة|الإجابة|الاجابة|الجواب|الحل|مفتاح\\s*الحل|Answer|Correct\\s*Answer|Correct)\\s*[:=\\-]\\s*(.+?)\\s*$",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );

    private static final Pattern EXPLANATION_LINE_PATTERN = Pattern.compile(
            "^\\s*(?:التفسير|الشرح|التعليل|توضيح|Explanation|Reason)\\s*[:=\\-]\\s*(.+?)\\s*$",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );

    private static final Pattern EXPLICIT_CORRECT_BADGE_PATTERN = Pattern.compile(
            "(?:\\[\\s*(?:صحيح|صح|correct|true)\\s*\\]|\\(\\s*(?:صحيح|correct)\\s*\\)|[✓✔])\\s*$",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );

    private static final Pattern MATH_OR_PHYSICS_PATTERN = Pattern.compile(
            "(?:[√∛∑∏∫∆ΔΩπθλμ±×÷≈≠≤≥∞^₀₁₂₃₄₅₆₇₈₉⁰¹²³⁴⁵⁶⁷⁸⁹]"
                    + "|\\\\(?:frac|sqrt|sum|int|alpha|beta|gamma|delta|theta|pi|omega)\\b"
                    + "|\\b(?:sin|cos|tan|log|ln|lim)\\s*\\("
                    + "|\\b[A-Z][a-z]?\\d+(?:[A-Z][a-z]?\\d*)+\\b"
                    + "|[a-zA-Zسصع]\\s*(?:\\^\\s*\\d+|=\\s*[-+0-9]))",
            Pattern.UNICODE_CASE
    );

    public List<ExtractedQuestionDraft> parseText(
            String rawText,
            Integer pageNumber,
            String sourceFileName,
            QuestionType preferredType,
            int startIndex,
            List<String> inheritedQualityWarnings,
            Double maxConfidenceCap) {
        if (rawText == null || rawText.isBlank()) {
            return List.of();
        }

        String normalized = rawText.replace("\r\n", "\n").replace('\r', '\n').trim();
        List<List<String>> blocks = splitIntoQuestionBlocks(normalized);
        List<ExtractedQuestionDraft> results = new ArrayList<>(blocks.size());

        int runningIndex = startIndex;
        for (List<String> block : blocks) {
            ExtractedQuestionDraft draft = parseSingleBlock(
                    block,
                    runningIndex,
                    pageNumber,
                    sourceFileName != null ? sourceFileName : "نص مُلصق",
                    preferredType,
                    inheritedQualityWarnings,
                    maxConfidenceCap
            );
            if (draft != null) {
                results.add(draft);
                runningIndex++;
            }
        }
        return results;
    }

    private List<List<String>> splitIntoQuestionBlocks(String text) {
        String[] rawLines = text.split("\n");
        List<List<String>> blocks = new ArrayList<>();
        List<String> current = new ArrayList<>();
        boolean seenExplicitHeaders = false;

        for (String line : rawLines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                if (!current.isEmpty() && !seenExplicitHeaders) {
                    blocks.add(new ArrayList<>(current));
                    current.clear();
                }
                continue;
            }

            Matcher headerMatcher = QUESTION_HEADER_PATTERN.matcher(trimmed);
            boolean isOption = OPTION_LINE_PATTERN.matcher(trimmed).matches();
            boolean isAnswer = ANSWER_LINE_PATTERN.matcher(trimmed).matches();
            boolean isExplanation = EXPLANATION_LINE_PATTERN.matcher(trimmed).matches();

            if (headerMatcher.matches() && !isOption && !isAnswer && !isExplanation) {
                seenExplicitHeaders = true;
                if (!current.isEmpty()) {
                    blocks.add(new ArrayList<>(current));
                    current.clear();
                }
                current.add(headerMatcher.group(1).trim());
            } else {
                current.add(trimmed);
            }
        }

        if (!current.isEmpty()) {
            blocks.add(current);
        }
        return blocks;
    }

    private ExtractedQuestionDraft parseSingleBlock(
            List<String> lines,
            int index,
            Integer pageNumber,
            String sourceFileName,
            QuestionType preferredType,
            List<String> inheritedQualityWarnings,
            Double maxConfidenceCap) {
        List<String> stemParts = new ArrayList<>();
        List<String> choices = new ArrayList<>();
        Set<Integer> markedCorrectIndices = new LinkedHashSet<>();
        String answerLineValue = null;
        String explanation = null;

        for (String line : lines) {
            Matcher expMatcher = EXPLANATION_LINE_PATTERN.matcher(line);
            if (expMatcher.matches()) {
                explanation = expMatcher.group(1).trim();
                continue;
            }

            Matcher ansMatcher = ANSWER_LINE_PATTERN.matcher(line);
            if (ansMatcher.matches()) {
                answerLineValue = ansMatcher.group(1).trim();
                continue;
            }

            List<String> expandedChoiceSegments = expandPossibleInlineChoices(line);
            if (!expandedChoiceSegments.isEmpty()) {
                for (String seg : expandedChoiceSegments) {
                    Matcher optMatcher = OPTION_LINE_PATTERN.matcher(seg);
                    if (optMatcher.matches()) {
                        boolean leadingStar = optMatcher.group(1) != null;
                        String rawOptionBody = optMatcher.group(4).trim();
                        boolean badgeCorrect = EXPLICIT_CORRECT_BADGE_PATTERN.matcher(rawOptionBody).find();
                        boolean trailingStar = rawOptionBody.endsWith("*") && !rawOptionBody.endsWith("**");
                        String cleanChoice = EXPLICIT_CORRECT_BADGE_PATTERN.matcher(rawOptionBody).replaceAll("").trim();
                        if (trailingStar) {
                            cleanChoice = cleanChoice.substring(0, cleanChoice.length() - 1).trim();
                        }
                        if (!cleanChoice.isEmpty()) {
                            int choiceIdx = choices.size();
                            choices.add(cleanChoice);
                            if (leadingStar || badgeCorrect || trailingStar) {
                                markedCorrectIndices.add(choiceIdx);
                            }
                        }
                    }
                }
                continue;
            }

            stemParts.add(line);
        }

        String stem = String.join(" ", stemParts).trim();
        if (stem.isEmpty()) {
            return null;
        }

        // Detect True/False prompt without explicit option lines
        if (choices.isEmpty() && looksLikeTrueFalsePrompt(stem)) {
            choices.add("صح");
            choices.add("خطأ");
        }

        // Resolve answer key if and ONLY if explicitly provided in answerLineValue or option markers
        if (answerLineValue != null && !answerLineValue.isBlank()) {
            markedCorrectIndices.addAll(resolveAnswerIndices(answerLineValue, choices));
        }

        QuestionType resolvedType = inferQuestionType(choices, markedCorrectIndices, preferredType);
        if (resolvedType == QuestionType.ESSAY) {
            choices.clear();
            markedCorrectIndices.clear();
        }

        boolean hasMath = containsMathOrScientificNotation(stem, choices);
        List<String> warnings = new ArrayList<>();
        if (inheritedQualityWarnings != null) {
            warnings.addAll(inheritedQualityWarnings);
        }

        List<Integer> finalSuggestedIndices = null;
        String finalSuggestedAnswer = null;

        if (resolvedType != QuestionType.ESSAY) {
            if (!markedCorrectIndices.isEmpty()) {
                finalSuggestedIndices = new ArrayList<>(markedCorrectIndices);
                finalSuggestedAnswer = finalSuggestedIndices.stream()
                        .filter(i -> i >= 0 && i < choices.size())
                        .map(choices::get)
                        .reduce((a, b) -> a + " ، " + b)
                        .orElse(answerLineValue);
            } else {
                // Prompt 06 C.60: NEVER invent or guess a correct answer!
                warnings.add(WARNING_MISSING_ANSWER);
            }
        } else if (answerLineValue != null && !answerLineValue.isBlank()) {
            finalSuggestedAnswer = answerLineValue;
            if (explanation == null) {
                explanation = "نموذج الإجابة المرجعي: " + answerLineValue;
            }
        }

        if (hasMath) {
            warnings.add(WARNING_MATH_EQUATION);
        }

        double confidence = 0.92;
        if (finalSuggestedIndices == null && resolvedType != QuestionType.ESSAY) {
            confidence = Math.min(confidence, 0.78);
        }
        if (hasMath) {
            confidence = Math.min(confidence, 0.70);
        }
        if (maxConfidenceCap != null) {
            confidence = Math.min(confidence, maxConfidenceCap);
        }

        boolean requiresHumanReview = confidence < 0.80
                || hasMath
                || (resolvedType != QuestionType.ESSAY && finalSuggestedIndices == null)
                || (inheritedQualityWarnings != null && !inheritedQualityWarnings.isEmpty());

        return new ExtractedQuestionDraft(
                index,
                stem,
                List.copyOf(choices),
                resolvedType,
                finalSuggestedIndices != null ? List.copyOf(finalSuggestedIndices) : null,
                finalSuggestedAnswer,
                explanation,
                pageNumber,
                sourceFileName,
                Math.round(confidence * 100.0) / 100.0,
                hasMath,
                requiresHumanReview,
                List.copyOf(warnings)
        );
    }

    private static List<String> expandPossibleInlineChoices(String line) {
        if (!OPTION_LINE_PATTERN.matcher(line).matches()) {
            return List.of();
        }
        String[] parts = INLINE_OPTIONS_SPLIT_PATTERN.split(line);
        List<String> valid = new ArrayList<>(parts.length);
        for (String p : parts) {
            String trimmed = p.trim();
            if (!trimmed.isEmpty() && OPTION_LINE_PATTERN.matcher(trimmed).matches()) {
                valid.add(trimmed);
            }
        }
        return valid.isEmpty() ? List.of(line) : valid;
    }

    private static boolean looksLikeTrueFalsePrompt(String stem) {
        String lower = stem.toLowerCase(Locale.ROOT);
        return lower.contains("صح أم خطأ")
                || lower.contains("صح ام خطا")
                || lower.contains("صح أو خطأ")
                || lower.contains("صواب أم خطأ")
                || lower.contains("(صح / خطأ)")
                || lower.contains("true or false");
    }

    private static QuestionType inferQuestionType(
            List<String> choices,
            Set<Integer> markedIndices,
            QuestionType preferredType) {
        if (choices.isEmpty()) {
            return QuestionType.ESSAY;
        }
        if (choices.size() == 2 && isTrueFalsePair(choices.get(0), choices.get(1))) {
            return QuestionType.TRUE_FALSE;
        }
        if (markedIndices.size() > 1) {
            return QuestionType.MCQ_MULTI;
        }
        if (preferredType == QuestionType.MCQ_MULTI && choices.size() >= 2) {
            return QuestionType.MCQ_MULTI;
        }
        return QuestionType.MCQ_SINGLE;
    }

    private static boolean isTrueFalsePair(String a, String b) {
        Set<String> norm = Set.of(normalizeWord(a), normalizeWord(b));
        return norm.equals(Set.of("صح", "خطا"))
                || norm.equals(Set.of("صواب", "خطا"))
                || norm.equals(Set.of("صحيحة", "خاطئة"))
                || norm.equals(Set.of("true", "false"));
    }

    private static String normalizeWord(String s) {
        return s.trim()
                .toLowerCase(Locale.ROOT)
                .replace('أ', 'ا')
                .replace('إ', 'ا')
                .replace('آ', 'ا')
                .replace('ة', 'ه');
    }

    private static Set<Integer> resolveAnswerIndices(String rawAnswer, List<String> choices) {
        Set<Integer> indices = new LinkedHashSet<>();
        if (choices.isEmpty()) {
            return indices;
        }
        String[] tokens = rawAnswer.split("[,،;/و\\s]+");
        for (String token : tokens) {
            String clean = token.replaceAll("[()\\[\\].:\\-]", "").trim();
            if (clean.isEmpty()) {
                continue;
            }
            Integer mapped = mapOptionLabelToIndex(clean);
            if (mapped != null && mapped < choices.size()) {
                indices.add(mapped);
                continue;
            }
            // Exact text match against choices (e.g. "صح", "خطأ", "نيوتن")
            for (int i = 0; i < choices.size(); i++) {
                if (normalizeWord(choices.get(i)).equals(normalizeWord(clean))
                        || normalizeWord(choices.get(i)).equals(normalizeWord(rawAnswer))) {
                    indices.add(i);
                }
            }
        }
        return indices;
    }

    private static Integer mapOptionLabelToIndex(String label) {
        return switch (label.toUpperCase(Locale.ROOT)) {
            case "أ", "ا", "A", "1", "١" -> 0;
            case "ب", "B", "2", "٢" -> 1;
            case "ج", "C", "3", "٣" -> 2;
            case "د", "D", "4", "٤" -> 3;
            case "ه", "هـ", "E", "5", "٥" -> 4;
            case "و", "F", "6", "٦" -> 5;
            default -> null;
        };
    }

    static boolean containsMathOrScientificNotation(String stem, List<String> choices) {
        if (MATH_OR_PHYSICS_PATTERN.matcher(stem).find()) {
            return true;
        }
        for (String c : choices) {
            if (MATH_OR_PHYSICS_PATTERN.matcher(c).find()) {
                return true;
            }
        }
        return false;
    }
}
