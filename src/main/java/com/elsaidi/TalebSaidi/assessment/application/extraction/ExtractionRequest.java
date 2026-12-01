package com.elsaidi.TalebSaidi.assessment.application.extraction;

import com.elsaidi.TalebSaidi.assessment.domain.QuestionType;

import java.util.List;

/**
 * Vendor-agnostic request passed to {@link QuestionExtractionProvider} (Wave 06 — ISS-06).
 */
public record ExtractionRequest(
        List<ExtractionSourceFile> files,
        String rawText,
        QuestionType preferredQuestionType,
        int maxQuestions
) {
}
