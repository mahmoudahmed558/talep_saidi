package com.elsaidi.TalebSaidi.grading.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Response payload returned after grading a single essay answer and aggregating attempt scores (GRD-002, GRD-003).
 */
public record GradeEssayAnswerResponse(
        UUID attemptId,
        UUID examId,
        Long examQuestionId,
        BigDecimal awardedScore,
        BigDecimal questionMaxMarks,
        Boolean correct,
        String feedback,
        UUID gradedBy,
        Instant gradedAt,
        String attemptStatus,
        BigDecimal autoScore,
        BigDecimal autoMaxScore,
        BigDecimal manualScore,
        BigDecimal manualMaxScore,
        BigDecimal finalScore,
        BigDecimal maxScore,
        BigDecimal percentage,
        int totalEssayCount,
        int gradedEssayCount,
        int pendingEssayCount,
        long scoreVersion,
        boolean idempotentReplay
) {
}
