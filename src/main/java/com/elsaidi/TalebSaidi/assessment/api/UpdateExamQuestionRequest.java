package com.elsaidi.TalebSaidi.assessment.api;

import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;

/**
 * Payload to update marks or sort order on an editable assessment question (ASM-005).
 */
public record UpdateExamQuestionRequest(
        @Positive(message = "marks must be strictly positive")
        BigDecimal marks,

        Integer sortOrder
) {}
