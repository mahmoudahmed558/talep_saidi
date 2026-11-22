package com.elsaidi.TalebSaidi.assessment.api;

import jakarta.validation.constraints.NotEmpty;

import java.util.List;

/**
 * Payload to reorder questions in an editable assessment (ASM-005).
 */
public record ReorderExamQuestionsRequest(
        @NotEmpty(message = "questionIds list must not be empty")
        List<Long> questionIds
) {}
