package com.elsaidi.TalebSaidi.grading.api;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * High-level assessment performance KPI summary for teacher analytics (GRD-006, Wave 05 ISS-07A-2).
 */
public record ExamReportSummaryView(
        UUID examId,
        String examTitle,
        String examKind,
        UUID courseId,
        String courseTitle,
        String scoreAggregationPolicy,
        BigDecimal totalMarks,
        BigDecimal passingMarks,
        long uniqueStudentsCount,
        long totalAttempts,
        long completedAttempts,
        long pendingManualAttempts,
        long inProgressAttempts,
        BigDecimal averageScore,
        BigDecimal maxScore,
        BigDecimal minScore,
        long passCount,
        long failCount,
        BigDecimal passRatePercentage
) {}
