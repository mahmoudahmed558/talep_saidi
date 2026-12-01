package com.elsaidi.TalebSaidi.assessment.api;

import com.elsaidi.TalebSaidi.assessment.domain.ExplanationPolicy;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionDifficulty;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Request payload for updating an existing ACTIVE Question Bank item with optional optimistic version check (ASM-002, Wave 06 ISS-06).
 */
public record UpdateQuestionRequest(
        @NotNull(message = "Question type is required")
        QuestionType type,

        @NotBlank(message = "Question prompt must not be blank")
        @Size(max = 10000, message = "Question prompt must not exceed 10000 characters")
        String prompt,

        @Size(max = 300, message = "Image key must not exceed 300 characters")
        String imageKey,

        @NotNull(message = "Question marks are required")
        @DecimalMin(value = "0.01", message = "Question marks must be greater than 0")
        @DecimalMax(value = "9999.99", message = "Question marks must not exceed 9999.99")
        BigDecimal marks,

        @Size(max = 5000, message = "Explanation must not exceed 5000 characters")
        String explanation,

        ExplanationPolicy explanationPolicy,

        @Size(max = 100, message = "Topic must not exceed 100 characters")
        String topic,

        @Size(max = 100, message = "Subject must not exceed 100 characters")
        String subject,

        QuestionDifficulty difficulty,

        @Size(max = 10, message = "A question cannot have more than 10 tags")
        List<@Size(max = 40, message = "Each tag must not exceed 40 characters") String> tags,

        @Valid
        List<QuestionOptionRequest> options,

        @Min(value = 0, message = "expectedVersion cannot be negative")
        Long expectedVersion,

        UUID groupId,

        Boolean detachGroup
) {
    public UpdateQuestionRequest(
            QuestionType type,
            String prompt,
            String imageKey,
            BigDecimal marks,
            String explanation,
            ExplanationPolicy explanationPolicy,
            String topic,
            String subject,
            QuestionDifficulty difficulty,
            List<String> tags,
            List<QuestionOptionRequest> options,
            Long expectedVersion
    ) {
        this(type, prompt, imageKey, marks, explanation, explanationPolicy, topic, subject, difficulty, tags, options, expectedVersion, null, null);
    }
}
