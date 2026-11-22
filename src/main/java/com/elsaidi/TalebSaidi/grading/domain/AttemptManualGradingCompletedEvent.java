package com.elsaidi.TalebSaidi.grading.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Domain event published when all manual essay questions of an attempt have been graded
 * and the attempt transitions atomically from {@code PENDING_MANUAL} to {@code GRADED}
 * (GRD-003, ready for GRD-005 student notification listeners).
 */
public record AttemptManualGradingCompletedEvent(
        UUID attemptId,
        UUID examId,
        UUID courseId,
        UUID teacherId,
        UUID studentId,
        BigDecimal autoScore,
        BigDecimal manualScore,
        BigDecimal finalScore,
        BigDecimal maxScore,
        BigDecimal percentage,
        long scoreVersion,
        UUID gradedBy,
        Instant completedAt
) {
}
