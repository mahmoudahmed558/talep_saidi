package com.elsaidi.TalebSaidi.grading.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;

/**
 * Request payload for atomically grading one or more essay answers within a single attempt (GRD-002, GRD-003).
 */
public record BatchGradeEssayAnswersRequest(
        @NotEmpty(message = "At least one essay grade item is required")
        List<@Valid Item> items,

        Long expectedVersion
) {
    public record Item(
            @NotNull(message = "examQuestionId is required")
            Long examQuestionId,

            @NotNull(message = "Awarded score is required")
            @DecimalMin(value = "0.00", message = "Awarded score must not be negative")
            BigDecimal score,

            @Size(max = 4000, message = "Feedback must not exceed 4000 characters")
            String feedback
    ) {
    }
}
