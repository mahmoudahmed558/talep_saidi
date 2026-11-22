package com.elsaidi.TalebSaidi.assessment.api;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * Single question draft answer entry for autosave or final submission capture (ASM-010, ASM-012).
 */
public record AutosaveAnswerItem(
        @NotNull(message = "examQuestionId is required")
        Long examQuestionId,

        List<Long> selectedOptionIds,

        @Size(max = 10_000, message = "answerText must not exceed 10000 characters")
        String answerText,

        @Size(max = 300, message = "answerImageKey must not exceed 300 characters")
        String answerImageKey,

        @Min(value = 0, message = "clientSeq must be >= 0")
        Long clientSeq
) {}
