package com.elsaidi.TalebSaidi.assessment.api;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Answer choice input payload for creating or updating an objective question (ASM-001, ASM-002).
 */
public record QuestionOptionRequest(
        @NotBlank(message = "Option text must not be blank")
        @Size(max = 2000, message = "Option text must not exceed 2000 characters")
        String text,
        boolean correct,
        @Min(value = 0, message = "Option sortOrder cannot be negative")
        Integer sortOrder
) {
    public QuestionOptionRequest(String text, boolean correct) {
        this(text, correct, null);
    }
}
