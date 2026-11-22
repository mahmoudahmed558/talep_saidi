package com.elsaidi.TalebSaidi.grading.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Paginated item in the teacher/assistant manual grading queue (GRD-001).
 * Student phone numbers are always masked per Egyptian Law 151/2020 (D-018).
 */
public record ManualGradingQueueItemView(
        UUID attemptId,
        UUID examId,
        String examKind,
        String examTitle,
        UUID courseId,
        String courseTitle,
        UUID studentId,
        String studentFullName,
        String studentMaskedPhone,
        int attemptNo,
        String status,
        String submitReason,
        Instant submittedAt,
        BigDecimal autoScore,
        BigDecimal manualScore,
        BigDecimal finalScore,
        BigDecimal maxScore,
        int totalEssayCount,
        int gradedEssayCount,
        int pendingEssayCount,
        long scoreVersion
) {
}
