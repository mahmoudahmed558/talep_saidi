package com.elsaidi.TalebSaidi.grading.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Domain event published when a teacher or authorized assistant adjusts a student's score (GRD-004, BR-12).
 *
 * <p>Consumable by auditing listeners and student notification services (GRD-005).</p>
 */
public record ExamScoreAdjustedEvent(
        UUID attemptId,
        UUID examId,
        UUID courseId,
        UUID teacherId,
        UUID studentId,
        Long examQuestionId,
        BigDecimal previousScore,
        BigDecimal newScore,
        BigDecimal scoreDelta,
        String reason,
        BigDecimal newFinalScore,
        BigDecimal maxScore,
        BigDecimal percentage,
        long scoreVersion,
        UUID adjustedBy,
        Instant adjustedAt
) {}
