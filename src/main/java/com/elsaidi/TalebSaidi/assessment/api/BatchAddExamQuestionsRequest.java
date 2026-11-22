package com.elsaidi.TalebSaidi.assessment.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;

import java.util.List;

/**
 * Payload to assemble multiple questions in batch into an assessment (ASM-005).
 */
public record BatchAddExamQuestionsRequest(
        @NotEmpty(message = "questions list must not be empty")
        List<@Valid AddExamQuestionRequest> questions
) {}
