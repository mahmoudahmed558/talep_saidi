package com.elsaidi.TalebSaidi.assessment.api;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Option projection in an assessment result review (ASM-014).
 * The {@link #correct} answer key is exposed ONLY when {@code solutionsAvailable} is {@code true};
 * otherwise it is {@code null} and omitted from JSON serialization.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record StudentExamResultOptionView(
        Long id,
        String text,
        Boolean correct,
        int sortOrder
) {}
