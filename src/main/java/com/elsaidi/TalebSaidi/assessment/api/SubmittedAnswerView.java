package com.elsaidi.TalebSaidi.assessment.api;

import java.util.List;

/**
 * Student's captured structured answer row returned after attempt submission (ASM-012).
 * Intentionally omits answer keys and explanations (governed by ASM-014 result disclosure policy).
 */
public record SubmittedAnswerView(
        Long examQuestionId,
        List<Long> selectedOptionIds,
        String answerText,
        String answerImageKey,
        boolean answered
) {}
