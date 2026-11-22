package com.elsaidi.TalebSaidi.grading.domain;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Objects;

/**
 * Pure domain policy governing manual essay score validation, feedback sanitization,
 * idempotent replay detection, and final score aggregation across objective and manual questions
 * (GRD-002, GRD-003, BR-10).
 *
 * <p><strong>Core invariants:</strong>
 * <ul>
 *   <li>Every score is normalized to scale 2 using {@link RoundingMode#HALF_UP}.</li>
 *   <li>An essay score must strictly satisfy {@code 0 <= score <= questionMaxMarks}.</li>
 *   <li><strong>GRD-003 DoD:</strong> If any essay question in the attempt remains ungraded
 *       ({@code pendingEssayCount > 0}), {@code finalScore} MUST remain {@code null} and
 *       the attempt status MUST stay {@code PENDING_MANUAL}.</li>
 *   <li>Once all essays are graded, {@code finalScore = autoScore + manualScore} (HALF_UP, scale 2),
 *       bounded by {@code maxScore}, and {@code status = GRADED}.</li>
 * </ul>
 * </p>
 */
public final class ScoreCalculationPolicy {

    public static final int SCORE_SCALE = 2;
    public static final RoundingMode ROUNDING_MODE = RoundingMode.HALF_UP;
    public static final int MAX_FEEDBACK_LENGTH = 4000;
    public static final String STATUS_IN_PROGRESS = "IN_PROGRESS";
    public static final String STATUS_PENDING_MANUAL = "PENDING_MANUAL";
    public static final String STATUS_GRADED = "GRADED";
    public static final String QUESTION_TYPE_ESSAY = "ESSAY";

    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(SCORE_SCALE, ROUNDING_MODE);
    private static final BigDecimal ONE_HUNDRED = new BigDecimal("100");

    private ScoreCalculationPolicy() {
    }

    /**
     * Validates that an essay score is non-null, non-negative, and does not exceed {@code questionMaxMarks},
     * then normalizes it to 2 decimal places using {@link RoundingMode#HALF_UP}.
     */
    public static BigDecimal validateAndNormalizeEssayScore(BigDecimal rawScore, BigDecimal questionMaxMarks) {
        if (questionMaxMarks == null || questionMaxMarks.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException(
                    ErrorCode.GRADING_SCORE_INVALID,
                    "Question maximum marks must be strictly positive");
        }
        BigDecimal normalizedMax = normalizeScale(questionMaxMarks);
        if (rawScore == null) {
            throw new BusinessException(
                    ErrorCode.GRADING_SCORE_INVALID,
                    "Awarded score is required");
        }
        if (rawScore.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException(
                    ErrorCode.GRADING_SCORE_INVALID,
                    "Awarded score must not be negative");
        }
        if (rawScore.compareTo(normalizedMax) > 0) {
            throw new BusinessException(
                    ErrorCode.GRADING_SCORE_INVALID,
                    "Awarded score (" + rawScore + ") exceeds question maximum marks (" + normalizedMax + ")");
        }
        BigDecimal normalized = normalizeScale(rawScore);
        if (normalized.compareTo(normalizedMax) > 0) {
            throw new BusinessException(
                    ErrorCode.GRADING_SCORE_INVALID,
                    "Rounded score (" + normalized + ") exceeds question maximum marks (" + normalizedMax + ")");
        }
        return normalized;
    }

    /**
     * Normalizes optional grader feedback: blank strings become {@code null}; rejects overly long feedback.
     */
    public static String normalizeFeedback(String rawFeedback) {
        if (rawFeedback == null) {
            return null;
        }
        String trimmed = rawFeedback.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > MAX_FEEDBACK_LENGTH) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED,
                    "Feedback must not exceed " + MAX_FEEDBACK_LENGTH + " characters");
        }
        return trimmed;
    }

    /**
     * Derives {@code attempt_answers.is_correct} for a manually graded essay:
     * {@code true} when full marks are awarded, {@code false} otherwise.
     */
    public static boolean deriveEssayCorrectness(BigDecimal normalizedScore, BigDecimal questionMaxMarks) {
        Objects.requireNonNull(normalizedScore, "normalizedScore must not be null");
        Objects.requireNonNull(questionMaxMarks, "questionMaxMarks must not be null");
        return normalizedScore.compareTo(normalizeScale(questionMaxMarks)) == 0;
    }

    /**
     * Determines whether an incoming grading submission matches an already-persisted essay grade
     * identically (safe idempotent retry on network timeout or double-click).
     */
    public static boolean isIdempotentReplay(
            BigDecimal existingScore,
            String existingFeedback,
            BigDecimal incomingNormalizedScore,
            String incomingNormalizedFeedback) {
        if (existingScore == null || incomingNormalizedScore == null) {
            return false;
        }
        boolean sameScore = normalizeScale(existingScore).compareTo(normalizeScale(incomingNormalizedScore)) == 0;
        boolean sameFeedback = Objects.equals(normalizeFeedback(existingFeedback), incomingNormalizedFeedback);
        return sameScore && sameFeedback;
    }

    /**
     * Aggregates objective auto-score and manual essay sub-scores into the authoritative attempt summary
     * (GRD-003).
     *
     * <p>Guarantees that {@code finalScore} remains {@code null} and {@code targetStatus} remains
     * {@code PENDING_MANUAL} as long as any essay question has {@code awardedScore == null}.</p>
     */
    public static FinalScoreSummary aggregateAttemptScores(
            BigDecimal rawAutoScore,
            BigDecimal rawAutoMaxScore,
            List<EssayScoreSlot> essaySlots) {
        BigDecimal autoScore = rawAutoScore != null ? normalizeScale(rawAutoScore) : ZERO;
        BigDecimal autoMaxScore = rawAutoMaxScore != null ? normalizeScale(rawAutoMaxScore) : ZERO;

        if (autoScore.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException(ErrorCode.GRADING_SCORE_INVALID, "autoScore cannot be negative");
        }
        if (autoMaxScore.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException(ErrorCode.GRADING_SCORE_INVALID, "autoMaxScore cannot be negative");
        }

        List<EssayScoreSlot> slots = essaySlots != null ? essaySlots : List.of();
        BigDecimal manualMaxSum = BigDecimal.ZERO;
        BigDecimal manualGradedSum = BigDecimal.ZERO;
        int totalEssayCount = slots.size();
        int gradedEssayCount = 0;

        for (EssayScoreSlot slot : slots) {
            Objects.requireNonNull(slot, "essaySlot must not be null");
            BigDecimal qMax = normalizeScale(Objects.requireNonNull(slot.maxMarks(), "slot.maxMarks must not be null"));
            manualMaxSum = manualMaxSum.add(qMax);
            if (slot.awardedScore() != null) {
                BigDecimal validated = validateAndNormalizeEssayScore(slot.awardedScore(), qMax);
                manualGradedSum = manualGradedSum.add(validated);
                gradedEssayCount++;
            }
        }

        BigDecimal manualMaxScore = normalizeScale(manualMaxSum);
        BigDecimal maxScore = normalizeScale(autoMaxScore.add(manualMaxScore));
        int pendingEssayCount = totalEssayCount - gradedEssayCount;

        if (pendingEssayCount > 0) {
            BigDecimal partialManualScore = gradedEssayCount > 0 ? normalizeScale(manualGradedSum) : null;
            return new FinalScoreSummary(
                    STATUS_PENDING_MANUAL,
                    autoScore,
                    autoMaxScore,
                    partialManualScore,
                    manualMaxScore,
                    null,
                    maxScore,
                    null,
                    totalEssayCount,
                    gradedEssayCount,
                    pendingEssayCount
            );
        }

        BigDecimal manualScore = totalEssayCount > 0 ? normalizeScale(manualGradedSum) : null;
        BigDecimal manualComponent = manualScore != null ? manualScore : ZERO;
        BigDecimal finalScore = normalizeScale(autoScore.add(manualComponent));

        if (finalScore.compareTo(maxScore) > 0) {
            throw new BusinessException(
                    ErrorCode.GRADING_SCORE_INVALID,
                    "Computed final score (" + finalScore + ") exceeds assessment maximum score (" + maxScore + ")");
        }

        BigDecimal percentage = maxScore.compareTo(BigDecimal.ZERO) > 0
                ? finalScore.multiply(ONE_HUNDRED).divide(maxScore, SCORE_SCALE, ROUNDING_MODE)
                : ZERO;

        return new FinalScoreSummary(
                STATUS_GRADED,
                autoScore,
                autoMaxScore,
                manualScore,
                manualMaxScore,
                finalScore,
                maxScore,
                percentage,
                totalEssayCount,
                gradedEssayCount,
                0
        );
    }

    public static BigDecimal normalizeScale(BigDecimal value) {
        return value.setScale(SCORE_SCALE, ROUNDING_MODE);
    }

    public record EssayScoreSlot(
            Long examQuestionId,
            BigDecimal maxMarks,
            BigDecimal awardedScore
    ) {
    }

    public record FinalScoreSummary(
            String targetStatus,
            BigDecimal autoScore,
            BigDecimal autoMaxScore,
            BigDecimal manualScore,
            BigDecimal manualMaxScore,
            BigDecimal finalScore,
            BigDecimal maxScore,
            BigDecimal percentage,
            int totalEssayCount,
            int gradedEssayCount,
            int pendingEssayCount
    ) {
        public boolean isCompleted() {
            return STATUS_GRADED.equals(targetStatus) && pendingEssayCount == 0 && finalScore != null;
        }
    }
}
