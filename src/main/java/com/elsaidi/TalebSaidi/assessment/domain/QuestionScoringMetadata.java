package com.elsaidi.TalebSaidi.assessment.domain;

import java.math.BigDecimal;

/**
 * Server-side scoring metadata derived from a {@link Question} for exam assembly, auto-grading,
 * and teacher analytics (ASM-001). Never leaks which specific option IDs are correct.
 */
public record QuestionScoringMetadata(
        QuestionType questionType,
        ScoringMode scoringMode,
        BigDecimal maxMarks,
        boolean autoGradable,
        boolean requiresManualGrading,
        int optionCount,
        int correctOptionCount,
        ExplanationPolicy explanationPolicy
) {
}
