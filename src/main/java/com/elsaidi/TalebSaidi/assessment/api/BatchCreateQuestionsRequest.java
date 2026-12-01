package com.elsaidi.TalebSaidi.assessment.api;

import com.elsaidi.TalebSaidi.assessment.domain.QuestionDifficulty;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Request payload for atomic, bounded, idempotent bulk creation of Question Bank items,
 * optionally creating or attaching to a {@code QuestionGroup} in the same transaction (Wave 06 — ISS-06).
 */
public record BatchCreateQuestionsRequest(
        @Size(max = 120, message = "Idempotency key must not exceed 120 characters")
        String idempotencyKey,

        UUID existingGroupId,

        @Valid
        CreateQuestionGroupRequest newGroup,

        QuestionType defaultType,

        QuestionDifficulty defaultDifficulty,

        BigDecimal defaultMarks,

        @Size(max = 100, message = "Default topic must not exceed 100 characters")
        String defaultTopic,

        @Size(max = 10, message = "Default tags cannot exceed 10 tags")
        List<@Size(max = 40, message = "Each tag must not exceed 40 characters") String> defaultTags,

        @NotEmpty(message = "Batch items must not be empty")
        @Valid
        List<BatchQuestionItemRequest> items
) {
}
