package com.elsaidi.TalebSaidi.grading.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Detailed manual grading workbench view for a single student attempt (GRD-001, GRD-003).
 */
public record ManualGradingAttemptDetailView(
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
        Instant startedAt,
        Instant submittedAt,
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
        List<EssayAnswerGradingItemView> essayAnswers
) {
}
