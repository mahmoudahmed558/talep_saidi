package com.elsaidi.TalebSaidi.grading.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Detailed student assessment grade projection in teacher reporting (GRD-006).
 *
 * <p>Student phone number is masked to protect PII according to platform privacy policy (D-018).</p>
 */
public record StudentExamScoreReportItemView(
        UUID attemptId,
        UUID studentId,
        String studentName,
        String studentMaskedPhone,
        int attemptNo,
        String status,
        String submitReason,
        Instant startedAt,
        Instant submittedAt,
        BigDecimal autoScore,
        BigDecimal manualScore,
        BigDecimal finalScore,
        BigDecimal totalMarks,
        BigDecimal percentage,
        boolean passed
) {}
