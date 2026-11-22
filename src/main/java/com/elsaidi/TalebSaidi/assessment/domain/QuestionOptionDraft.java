package com.elsaidi.TalebSaidi.assessment.domain;

/**
 * Immutable input value object representing a candidate answer option during Question creation or update (ASM-001).
 */
public record QuestionOptionDraft(
        String text,
        boolean correct,
        Integer sortOrder
) {
    public QuestionOptionDraft(String text, boolean correct) {
        this(text, correct, null);
    }
}
