package com.elsaidi.TalebSaidi.assessment.api;

import com.elsaidi.TalebSaidi.assessment.domain.ExplanationPolicy;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionDifficulty;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;

/**
 * Single question item inside an atomic batch creation payload.
 * Any null {@code type}, {@code difficulty}, {@code marks}, {@code topic}, or {@code tags}
 * inherits from the target {@code QuestionGroup} or batch-level defaults, while non-null values
 * act as explicit per-question overrides (Wave 06 — ISS-06).
 */
public record BatchQuestionItemRequest(
        QuestionType type,

        @Size(max = 10000, message = "Question prompt must not exceed 10000 characters")
        String prompt,

        @Size(max = 300, message = "Image key must not exceed 300 characters")
        String imageKey,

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
        List<QuestionOptionRequest> options
) {
}
