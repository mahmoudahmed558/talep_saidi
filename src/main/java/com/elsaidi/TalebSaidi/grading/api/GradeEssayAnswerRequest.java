package com.elsaidi.TalebSaidi.grading.api;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * Request payload for manually grading a single essay answer (GRD-002).
 */
public record GradeEssayAnswerRequest(
        @NotNull(message = "Awarded score is required")
        @DecimalMin(value = "0.00", message = "Awarded score must not be negative")
        BigDecimal score,

        @Size(max = 4000, message = "Feedback must not exceed 4000 characters")
        String feedback,

        Long expectedVersion
) {
}
