package com.elsaidi.TalebSaidi.assessment.domain;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Pure domain codec & validator for {@code exam_attempts.answers_draft} JSONB entries (ASM-010, ASM-012).
 *
 * <p>Canonical JSONB entry shape per frozen {@code exam_question_id}:
 * <pre>
 * {
 *   "o": [101, 102],          // selected_option_ids (validated against frozen exam_question_options)
 *   "t": "student text",      // optional essay/short text answer
 *   "img": "uploads/ans.jpg", // optional essay answer image key
 *   "seq": 5,                 // optional client monotonic sequence for out-of-order protection
 *   "savedAt": "2026-11-22T18:40:00Z"
 * }
 * </pre>
 * </p>
 */
public final class AttemptDraftCodec {

    public static final int MAX_ANSWER_TEXT_LENGTH = 10_000;
    public static final int MAX_ANSWER_IMAGE_KEY_LENGTH = 300;
    public static final int MAX_BATCH_ANSWERS = 250;

    private static final String KEY_OPTIONS = "o";
    private static final String KEY_TEXT = "t";
    private static final String KEY_IMAGE = "img";
    private static final String KEY_SEQ = "seq";
    private static final String KEY_SAVED_AT = "savedAt";

    private AttemptDraftCodec() {}

    /**
     * Normalized incoming answer command decoupled from web DTOs.
     */
    public record IncomingAnswer(
            Long examQuestionId,
            List<Long> selectedOptionIds,
            String answerText,
            String answerImageKey,
            Long clientSeq
    ) {}

    /**
     * Structured answer extracted from JSONB draft for {@code attempt_answers} materialization (ASM-012).
     */
    public record ExtractedAnswer(
            Long[] selectedOptionIds,
            String answerText,
            String answerImageKey
    ) {
        public boolean hasResponse() {
            boolean hasOpts = selectedOptionIds != null && selectedOptionIds.length > 0;
            boolean hasText = answerText != null && !answerText.isBlank();
            boolean hasImg = answerImageKey != null && !answerImageKey.isBlank();
            return hasOpts || hasText || hasImg;
        }
    }

    /**
     * Result of validating and merging incoming answers against an existing draft map with out-of-order {@code seq} protection.
     */
    public record DraftMergeResult(
            Map<String, Object> jsonPatchToApply,
            Map<String, Object> mergedFullDraft,
            List<Long> savedQuestionIds,
            List<Long> skippedOutOfOrderQuestionIds
    ) {}

    /**
     * Validates incoming answers against the frozen {@code exam_questions} snapshot and computes the atomic
     * JSONB patch while rejecting stale out-of-order updates where {@code incoming.clientSeq < existing.seq}.
     */
    public static DraftMergeResult validateAndBuildPatch(
            Map<Long, ExamQuestion> frozenQuestionsById,
            Map<String, Object> currentDraft,
            List<IncomingAnswer> incomingAnswers,
            Instant serverNowUtc) {
        Objects.requireNonNull(frozenQuestionsById, "frozenQuestionsById must not be null");
        Objects.requireNonNull(serverNowUtc, "serverNowUtc must not be null");

        Map<String, Object> merged = currentDraft != null ? new LinkedHashMap<>(currentDraft) : new LinkedHashMap<>();
        Map<String, Object> patch = new LinkedHashMap<>();
        List<Long> savedIds = new ArrayList<>();
        List<Long> skippedIds = new ArrayList<>();

        if (incomingAnswers == null || incomingAnswers.isEmpty()) {
            return new DraftMergeResult(patch, merged, savedIds, skippedIds);
        }
        if (incomingAnswers.size() > MAX_BATCH_ANSWERS) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED,
                    "Autosave payload cannot exceed " + MAX_BATCH_ANSWERS + " answers per request");
        }

        for (IncomingAnswer item : incomingAnswers) {
            if (item == null || item.examQuestionId() == null) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "examQuestionId is required for every answer item");
            }
            ExamQuestion question = frozenQuestionsById.get(item.examQuestionId());
            if (question == null) {
                throw new BusinessException(
                        ErrorCode.VALIDATION_FAILED,
                        "Question " + item.examQuestionId() + " does not belong to this exam snapshot");
            }

            List<Long> cleanOptions = validateAndDeduplicateOptions(question, item.selectedOptionIds());
            String cleanText = validateOptionalText(item.answerText(), "answerText", MAX_ANSWER_TEXT_LENGTH);
            String cleanImage = validateOptionalText(item.answerImageKey(), "answerImageKey", MAX_ANSWER_IMAGE_KEY_LENGTH);

            if (item.clientSeq() != null && item.clientSeq() < 0) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "clientSeq must be >= 0");
            }

            String qKey = String.valueOf(item.examQuestionId());
            Long existingSeq = readExistingSeq(merged.get(qKey));
            if (item.clientSeq() != null && existingSeq != null && item.clientSeq() < existingSeq) {
                // Out-of-order delayed network packet: preserve newer answer and do NOT overwrite
                skippedIds.add(item.examQuestionId());
                continue;
            }

            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put(KEY_OPTIONS, cleanOptions);
            if (cleanText != null) {
                entry.put(KEY_TEXT, cleanText);
            }
            if (cleanImage != null) {
                entry.put(KEY_IMAGE, cleanImage);
            }
            Long effectiveSeq = item.clientSeq() != null ? item.clientSeq() : existingSeq;
            if (effectiveSeq != null) {
                entry.put(KEY_SEQ, effectiveSeq);
            }
            entry.put(KEY_SAVED_AT, serverNowUtc.toString());

            patch.put(qKey, entry);
            merged.put(qKey, entry);
            savedIds.add(item.examQuestionId());
        }

        return new DraftMergeResult(patch, merged, savedIds, skippedIds);
    }

    /**
     * Extracts a clean structured answer for a frozen {@code examQuestion} from the attempt's {@code answers_draft}.
     * Unknown or corrupted option IDs are defensively filtered against the frozen option set.
     */
    public static ExtractedAnswer extractAnswer(ExamQuestion question, Map<String, Object> fullDraft) {
        Objects.requireNonNull(question, "question must not be null");
        if (fullDraft == null || fullDraft.isEmpty()) {
            return new ExtractedAnswer(new Long[0], null, null);
        }
        Object rawEntry = fullDraft.get(String.valueOf(question.getId()));
        if (!(rawEntry instanceof Map<?, ?> map)) {
            return new ExtractedAnswer(new Long[0], null, null);
        }

        Set<Long> allowedOptionIds = question.getOptions() == null
                ? Set.of()
                : question.getOptions().stream().map(ExamQuestionOption::getId).collect(Collectors.toSet());

        List<Long> parsedOptions = new ArrayList<>();
        Object rawOptions = map.get(KEY_OPTIONS);
        if (rawOptions instanceof Collection<?> col && question.getType() != QuestionType.ESSAY) {
            LinkedHashSet<Long> dedup = new LinkedHashSet<>();
            for (Object elem : col) {
                Long parsed = toLongOrNull(elem);
                if (parsed != null && allowedOptionIds.contains(parsed)) {
                    dedup.add(parsed);
                }
            }
            parsedOptions.addAll(dedup);
            if ((question.getType() == QuestionType.MCQ_SINGLE || question.getType() == QuestionType.TRUE_FALSE)
                    && parsedOptions.size() > 1) {
                parsedOptions = List.of(parsedOptions.get(0));
            }
        }

        String text = toCleanStringOrNull(map.get(KEY_TEXT), MAX_ANSWER_TEXT_LENGTH);
        String img = toCleanStringOrNull(map.get(KEY_IMAGE), MAX_ANSWER_IMAGE_KEY_LENGTH);

        return new ExtractedAnswer(parsedOptions.toArray(Long[]::new), text, img);
    }

    private static List<Long> validateAndDeduplicateOptions(ExamQuestion question, List<Long> rawOptionIds) {
        if (rawOptionIds == null || rawOptionIds.isEmpty()) {
            return List.of();
        }
        if (question.getType() == QuestionType.ESSAY) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED,
                    "ESSAY question " + question.getId() + " cannot have selectedOptionIds");
        }

        LinkedHashSet<Long> dedup = new LinkedHashSet<>();
        for (Long optId : rawOptionIds) {
            if (optId == null) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "selectedOptionIds must not contain null");
            }
            dedup.add(optId);
        }

        if ((question.getType() == QuestionType.MCQ_SINGLE || question.getType() == QuestionType.TRUE_FALSE)
                && dedup.size() > 1) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED,
                    question.getType() + " question " + question.getId() + " allows at most 1 selected option");
        }

        Set<Long> validOptionIds = question.getOptions() == null
                ? Set.of()
                : question.getOptions().stream().map(ExamQuestionOption::getId).collect(Collectors.toSet());

        for (Long optId : dedup) {
            if (!validOptionIds.contains(optId)) {
                throw new BusinessException(
                        ErrorCode.VALIDATION_FAILED,
                        "Option " + optId + " does not belong to exam question " + question.getId());
            }
        }
        return new ArrayList<>(dedup);
    }

    private static String validateOptionalText(String raw, String fieldName, int maxLength) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > maxLength) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED,
                    fieldName + " must not exceed " + maxLength + " characters");
        }
        return trimmed;
    }

    private static Long readExistingSeq(Object rawEntry) {
        if (rawEntry instanceof Map<?, ?> map) {
            return toLongOrNull(map.get(KEY_SEQ));
        }
        return null;
    }

    private static Long toLongOrNull(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number n) {
            return n.longValue();
        }
        if (value instanceof String s && !s.isBlank()) {
            try {
                return Long.parseLong(s.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private static String toCleanStringOrNull(Object value, int maxLength) {
        if (value == null) {
            return null;
        }
        String s = value.toString().trim();
        if (s.isEmpty()) {
            return null;
        }
        return s.length() <= maxLength ? s : s.substring(0, maxLength);
    }
}
