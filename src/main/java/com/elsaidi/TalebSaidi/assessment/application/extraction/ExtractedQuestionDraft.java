package com.elsaidi.TalebSaidi.assessment.application.extraction;

import com.elsaidi.TalebSaidi.assessment.domain.QuestionType;

import java.util.List;

/**
 * Strict structured output schema for a single extracted staging question (Wave 06 — ISS-06).
 *
 * <p><strong>Non-negotiable safety invariant:</strong> {@code suggestedCorrectIndices} and
 * {@code suggestedAnswer} MUST remain {@code null} whenever the source document does not
 * explicitly mark the correct answer. The system must NEVER invent or guess an answer key.</p>
 */
public record ExtractedQuestionDraft(
        int index,
        String stem,
        List<String> choices,
        QuestionType questionType,
        List<Integer> suggestedCorrectIndices,
        String suggestedAnswer,
        String explanation,
        Integer pageNumber,
        String sourceFileName,
        double confidence,
        boolean containsMathOrEquation,
        boolean requiresHumanReview,
        List<String> warnings
) {
}
