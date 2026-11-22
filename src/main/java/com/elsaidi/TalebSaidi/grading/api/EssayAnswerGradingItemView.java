package com.elsaidi.TalebSaidi.grading.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Single essay question and student answer inside the manual grading workbench (GRD-001, GRD-002).
 */
public record EssayAnswerGradingItemView(
        Long examQuestionId,
        int sortOrder,
        String questionText,
        String questionImageKey,
        BigDecimal maxMarks,
        String modelAnswerRubric,
        String studentAnswerText,
        String studentAnswerImageKey,
        boolean hasStudentResponse,
        BigDecimal awardedScore,
        Boolean correct,
        String feedback,
        UUID gradedBy,
        String gradedByName,
        Instant gradedAt,
        boolean pending
) {
}
