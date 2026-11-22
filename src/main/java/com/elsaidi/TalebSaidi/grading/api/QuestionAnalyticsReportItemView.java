package com.elsaidi.TalebSaidi.grading.api;

import java.math.BigDecimal;

/**
 * Question error rate and performance metrics projection (GRD-006).
 *
 * <p>Enables the teacher to identify the most missed questions and target remedial instruction.</p>
 */
public record QuestionAnalyticsReportItemView(
        Long examQuestionId,
        int sortOrder,
        String type,
        String text,
        BigDecimal marks,
        long totalAnswersCount,
        long correctAnswersCount,
        long incorrectAnswersCount,
        BigDecimal averageScore,
        BigDecimal errorRatePercentage
) {}
