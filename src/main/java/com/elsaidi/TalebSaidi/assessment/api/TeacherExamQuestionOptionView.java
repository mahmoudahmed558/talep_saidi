package com.elsaidi.TalebSaidi.assessment.api;

/**
 * Teacher-facing view of an assessment question option, exposing correct answer metadata (ASM-005).
 */
public record TeacherExamQuestionOptionView(
        Long id,
        String text,
        boolean correct,
        int sortOrder
) {}
