package com.elsaidi.TalebSaidi.grading.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Deduplicated per-student assessment grade projection in teacher reporting (GRD-006, Wave 05 ISS-07A-2).
 *
 * <p>Each student appears strictly ONCE with their canonical {@link #officialScore} (also mirrored in
 * {@link #finalScore} for wire compatibility) computed according to {@link #scoreAggregationPolicy},
 * alongside {@link #firstScore}, {@link #highestScore}, {@link #latestScore}, and {@link #attemptsCount}.
 * Student phone number is masked to protect PII according to platform privacy policy (D-018).</p>
 */
public record StudentExamScoreReportItemView(
        UUID attemptId,
        UUID studentId,
        String studentName,
        String studentMaskedPhone,
        int attemptNo,
        int attemptsCount,
        String scoreAggregationPolicy,
        String status,
        String submitReason,
        Instant startedAt,
        Instant submittedAt,
        BigDecimal autoScore,
        BigDecimal manualScore,
        BigDecimal finalScore,
        BigDecimal officialScore,
        BigDecimal firstScore,
        BigDecimal highestScore,
        BigDecimal latestScore,
        BigDecimal totalMarks,
        BigDecimal percentage,
        boolean passed
) {}
