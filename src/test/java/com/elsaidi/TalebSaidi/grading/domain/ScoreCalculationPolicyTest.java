package com.elsaidi.TalebSaidi.grading.domain;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Pure domain unit tests for {@link ScoreCalculationPolicy} (GRD-002 & GRD-003).
 */
class ScoreCalculationPolicyTest {

    @ParameterizedTest(name = "validateAndNormalizeEssayScore({0} / {1}) -> {2}")
    @CsvSource({
            "0, 5.00, 0.00",
            "0.00, 5.00, 0.00",
            "2.5, 5.00, 2.50",
            "2.345, 5.00, 2.35",
            "2.344, 5.00, 2.34",
            "4.996, 5.00, 5.00",
            "5.00, 5.00, 5.00"
    })
    @DisplayName("GRD-002: Valid essay scores are accepted and HALF_UP rounded to 2 decimals")
    void validEssayScoresAreNormalized(String raw, String max, String expected) {
        BigDecimal result = ScoreCalculationPolicy.validateAndNormalizeEssayScore(
                new BigDecimal(raw), new BigDecimal(max));
        assertThat(result).isEqualByComparingTo(new BigDecimal(expected));
        assertThat(result.scale()).isEqualTo(2);
    }

    @Test
    @DisplayName("GRD-002: Null, negative, or over-max essay scores are strictly rejected with GRD-003")
    void invalidEssayScoresAreRejected() {
        BigDecimal max = new BigDecimal("5.00");

        assertThatThrownBy(() -> ScoreCalculationPolicy.validateAndNormalizeEssayScore(null, max))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.GRADING_SCORE_INVALID);

        assertThatThrownBy(() -> ScoreCalculationPolicy.validateAndNormalizeEssayScore(new BigDecimal("-0.01"), max))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.GRADING_SCORE_INVALID);

        assertThatThrownBy(() -> ScoreCalculationPolicy.validateAndNormalizeEssayScore(new BigDecimal("5.01"), max))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.GRADING_SCORE_INVALID);

        assertThatThrownBy(() -> ScoreCalculationPolicy.validateAndNormalizeEssayScore(new BigDecimal("5.001"), max))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.GRADING_SCORE_INVALID);

        assertThatThrownBy(() -> ScoreCalculationPolicy.validateAndNormalizeEssayScore(BigDecimal.ONE, BigDecimal.ZERO))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.GRADING_SCORE_INVALID);
    }

    @Test
    @DisplayName("GRD-002: Feedback normalization trims text, collapses blank to null, and enforces 4000-char ceiling")
    void feedbackNormalization() {
        assertThat(ScoreCalculationPolicy.normalizeFeedback(null)).isNull();
        assertThat(ScoreCalculationPolicy.normalizeFeedback("   \t\n  ")).isNull();
        assertThat(ScoreCalculationPolicy.normalizeFeedback("  إجابة نموذجية ممتازة  "))
                .isEqualTo("إجابة نموذجية ممتازة");

        String maxLen = "أ".repeat(ScoreCalculationPolicy.MAX_FEEDBACK_LENGTH);
        assertThat(ScoreCalculationPolicy.normalizeFeedback(maxLen)).hasSize(ScoreCalculationPolicy.MAX_FEEDBACK_LENGTH);

        String tooLong = "أ".repeat(ScoreCalculationPolicy.MAX_FEEDBACK_LENGTH + 1);
        assertThatThrownBy(() -> ScoreCalculationPolicy.normalizeFeedback(tooLong))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    @DisplayName("GRD-002: Essay correctness & idempotent replay comparison")
    void correctnessAndIdempotentReplay() {
        assertThat(ScoreCalculationPolicy.deriveEssayCorrectness(new BigDecimal("5.00"), new BigDecimal("5.00"))).isTrue();
        assertThat(ScoreCalculationPolicy.deriveEssayCorrectness(new BigDecimal("4.99"), new BigDecimal("5.00"))).isFalse();
        assertThat(ScoreCalculationPolicy.deriveEssayCorrectness(new BigDecimal("0.00"), new BigDecimal("5.00"))).isFalse();

        // Identical score (different BigDecimal scale) and trimmed feedback -> idempotent replay
        assertThat(ScoreCalculationPolicy.isIdempotentReplay(
                new BigDecimal("4.5"), "  أحسنت ", new BigDecimal("4.50"), "أحسنت")).isTrue();
        assertThat(ScoreCalculationPolicy.isIdempotentReplay(
                new BigDecimal("4.50"), "   ", new BigDecimal("4.50"), null)).isTrue();

        // Different score or feedback -> NOT an idempotent replay
        assertThat(ScoreCalculationPolicy.isIdempotentReplay(
                new BigDecimal("4.50"), "أحسنت", new BigDecimal("4.00"), "أحسنت")).isFalse();
        assertThat(ScoreCalculationPolicy.isIdempotentReplay(
                new BigDecimal("4.50"), "أحسنت", new BigDecimal("4.50"), "ممتاز")).isFalse();
        assertThat(ScoreCalculationPolicy.isIdempotentReplay(
                null, null, new BigDecimal("4.50"), null)).isFalse();
    }

    @Test
    @DisplayName("GRD-003 DoD: Partially graded essays MUST keep status=PENDING_MANUAL and finalScore=NULL")
    void partialManualGradingKeepsPendingAndNullFinalScore() {
        ScoreCalculationPolicy.FinalScoreSummary summaryZeroGraded = ScoreCalculationPolicy.aggregateAttemptScores(
                new BigDecimal("4.50"),
                new BigDecimal("5.00"),
                List.of(
                        new ScoreCalculationPolicy.EssayScoreSlot(101L, new BigDecimal("3.50"), null),
                        new ScoreCalculationPolicy.EssayScoreSlot(102L, new BigDecimal("4.00"), null)
                )
        );
        assertThat(summaryZeroGraded.targetStatus()).isEqualTo(ScoreCalculationPolicy.STATUS_PENDING_MANUAL);
        assertThat(summaryZeroGraded.isCompleted()).isFalse();
        assertThat(summaryZeroGraded.autoScore()).isEqualByComparingTo("4.50");
        assertThat(summaryZeroGraded.manualScore()).isNull();
        assertThat(summaryZeroGraded.finalScore()).isNull();
        assertThat(summaryZeroGraded.percentage()).isNull();
        assertThat(summaryZeroGraded.maxScore()).isEqualByComparingTo("12.50");
        assertThat(summaryZeroGraded.pendingEssayCount()).isEqualTo(2);

        ScoreCalculationPolicy.FinalScoreSummary summaryOneOfTwoGraded = ScoreCalculationPolicy.aggregateAttemptScores(
                new BigDecimal("4.50"),
                new BigDecimal("5.00"),
                List.of(
                        new ScoreCalculationPolicy.EssayScoreSlot(101L, new BigDecimal("3.50"), new BigDecimal("2.75")),
                        new ScoreCalculationPolicy.EssayScoreSlot(102L, new BigDecimal("4.00"), null)
                )
        );
        assertThat(summaryOneOfTwoGraded.targetStatus()).isEqualTo(ScoreCalculationPolicy.STATUS_PENDING_MANUAL);
        assertThat(summaryOneOfTwoGraded.isCompleted()).isFalse();
        assertThat(summaryOneOfTwoGraded.manualScore()).isEqualByComparingTo("2.75");
        assertThat(summaryOneOfTwoGraded.finalScore()).isNull();
        assertThat(summaryOneOfTwoGraded.percentage()).isNull();
        assertThat(summaryOneOfTwoGraded.gradedEssayCount()).isEqualTo(1);
        assertThat(summaryOneOfTwoGraded.pendingEssayCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("GRD-003: Mixed objective + essay grading computes exact finalScore, maxScore, and HALF_UP percentage")
    void mixedGradingComputesExactFinalScoreAndRounding() {
        // Auto: 1.335 -> 1.34 / 3.00; Essay 1: 1.665 -> 1.67 / 3.00; Essay 2: 2.00 / 3.00 => 5.01 / 9.00 = 55.6666...% -> 55.67%
        ScoreCalculationPolicy.FinalScoreSummary summary = ScoreCalculationPolicy.aggregateAttemptScores(
                new BigDecimal("1.335"),
                new BigDecimal("3.00"),
                List.of(
                        new ScoreCalculationPolicy.EssayScoreSlot(201L, new BigDecimal("3.00"), new BigDecimal("1.665")),
                        new ScoreCalculationPolicy.EssayScoreSlot(202L, new BigDecimal("3.00"), new BigDecimal("2.00"))
                )
        );

        assertThat(summary.targetStatus()).isEqualTo(ScoreCalculationPolicy.STATUS_GRADED);
        assertThat(summary.isCompleted()).isTrue();
        assertThat(summary.autoScore()).isEqualByComparingTo("1.34");
        assertThat(summary.autoMaxScore()).isEqualByComparingTo("3.00");
        assertThat(summary.manualScore()).isEqualByComparingTo("3.67");
        assertThat(summary.manualMaxScore()).isEqualByComparingTo("6.00");
        assertThat(summary.finalScore()).isEqualByComparingTo("5.01");
        assertThat(summary.maxScore()).isEqualByComparingTo("9.00");
        assertThat(summary.percentage()).isEqualByComparingTo("55.67");
        assertThat(summary.totalEssayCount()).isEqualTo(2);
        assertThat(summary.gradedEssayCount()).isEqualTo(2);
        assertThat(summary.pendingEssayCount()).isEqualTo(0);
    }

    @Test
    @DisplayName("GRD-003: Pure essay exam (no objective questions) and zero-score essay completion work cleanly")
    void pureEssayAndZeroScoreCompletion() {
        ScoreCalculationPolicy.FinalScoreSummary pureEssay = ScoreCalculationPolicy.aggregateAttemptScores(
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                List.of(new ScoreCalculationPolicy.EssayScoreSlot(301L, new BigDecimal("3.00"), new BigDecimal("1.00")))
        );
        assertThat(pureEssay.isCompleted()).isTrue();
        assertThat(pureEssay.autoScore()).isEqualByComparingTo("0.00");
        assertThat(pureEssay.manualScore()).isEqualByComparingTo("1.00");
        assertThat(pureEssay.finalScore()).isEqualByComparingTo("1.00");
        assertThat(pureEssay.maxScore()).isEqualByComparingTo("3.00");
        assertThat(pureEssay.percentage()).isEqualByComparingTo("33.33");

        ScoreCalculationPolicy.FinalScoreSummary zeroManual = ScoreCalculationPolicy.aggregateAttemptScores(
                new BigDecimal("2.50"),
                new BigDecimal("2.50"),
                List.of(new ScoreCalculationPolicy.EssayScoreSlot(302L, new BigDecimal("2.50"), BigDecimal.ZERO))
        );
        assertThat(zeroManual.isCompleted()).isTrue();
        assertThat(zeroManual.manualScore()).isEqualByComparingTo("0.00");
        assertThat(zeroManual.finalScore()).isEqualByComparingTo("2.50");
        assertThat(zeroManual.percentage()).isEqualByComparingTo("50.00");
    }
}
