package com.elsaidi.TalebSaidi.assessment.domain;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Strictly student-safe question projection (ASM-001).
 *
 * <p><strong>Security invariant (Correct Answer Server-Side Only):</strong>
 * Option records intentionally omit any {@code isCorrect} flag so student-facing APIs can never
 * accidentally serialize answer keys. {@code explanation} is {@code null} during active attempts and
 * populated only when permitted by {@link ExplanationPolicy#isVisibleToStudent(boolean, boolean)}.</p>
 */
public record StudentQuestionProjection(
        UUID questionId,
        QuestionType type,
        String prompt,
        String imageKey,
        BigDecimal marks,
        List<StudentOptionProjection> options,
        String explanation
) {
    public record StudentOptionProjection(
            Long optionId,
            String text,
            int sortOrder
    ) {
    }
}
