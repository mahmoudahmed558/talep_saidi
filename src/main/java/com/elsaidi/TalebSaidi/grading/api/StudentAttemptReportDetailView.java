package com.elsaidi.TalebSaidi.grading.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Individual attempt row returned when a teacher drills down into a specific student's attempts
 * for an assessment (Wave 05 — ISS-07A-2).
 */
public record StudentAttemptReportDetailView(
        UUID attemptId,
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
        boolean official
) {}
