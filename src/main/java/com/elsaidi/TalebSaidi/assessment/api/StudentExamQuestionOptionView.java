package com.elsaidi.TalebSaidi.assessment.api;

/**
 * Student-facing view of an assessment question option.
 *
 * <p><strong>Security invariant:</strong> Strips {@code isCorrect} completely to prevent
 * answer key leakage to browser inspect / network payloads (BR-11, ASM-005).</p>
 */
public record StudentExamQuestionOptionView(
        Long id,
        String text,
        int sortOrder
) {}
