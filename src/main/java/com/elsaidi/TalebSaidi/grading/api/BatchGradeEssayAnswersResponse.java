package com.elsaidi.TalebSaidi.grading.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Response payload returned after atomically grading one or more essay answers of an attempt (GRD-002, GRD-003).
 */
public record BatchGradeEssayAnswersResponse(
        UUID attemptId,
        UUID examId,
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
        boolean idempotentReplay,
        List<GradedItem> gradedItems
) {
    public record GradedItem(
            Long examQuestionId,
            BigDecimal awardedScore,
            BigDecimal questionMaxMarks,
            Boolean correct,
            String feedback,
            UUID gradedBy,
            Instant gradedAt,
            boolean idempotentReplay
    ) {
    }
}
