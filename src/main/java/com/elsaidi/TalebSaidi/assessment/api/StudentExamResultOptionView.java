package com.elsaidi.TalebSaidi.assessment.api;

/**
 * Option projection in an assessment result review (ASM-014).
 * The {@link #correct} answer key is exposed ONLY after the exam results policy is satisfied.
 */
public record StudentExamResultOptionView(
        Long id,
        String text,
        boolean correct,
        int sortOrder
) {}
