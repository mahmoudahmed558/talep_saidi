package com.elsaidi.TalebSaidi.assessment.api;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Payload to assemble a question from the teacher's Question Bank into an assessment (ASM-005).
 */
public record AddExamQuestionRequest(
        @NotNull(message = "questionId is required")
        UUID questionId,

        @Positive(message = "overrideMarks must be strictly positive")
        BigDecimal overrideMarks,

        Integer sortOrder
) {}
