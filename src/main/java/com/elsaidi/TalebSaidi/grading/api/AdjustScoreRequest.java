package com.elsaidi.TalebSaidi.grading.api;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * Request payload for adjusting a previously graded question score (GRD-004, BR-12).
 *
 * <p><strong>Business Rule Invariant (BR-12):</strong> Adjustment reason is strictly mandatory
 * and must contain between 5 and 500 characters, explaining the pedagogical or administrative
 * justification for altering the score.</p>
 */
public record AdjustScoreRequest(
        @NotNull(message = "New score is required")
        @DecimalMin(value = "0.0", message = "Score cannot be negative")
        BigDecimal newScore,

        @NotBlank(message = "Adjustment reason is mandatory (BR-12)")
        @Size(min = 5, max = 500, message = "Adjustment reason must be between 5 and 500 characters")
        String reason,

        @Size(max = 2000, message = "Feedback cannot exceed 2000 characters")
        String feedback,

        Long expectedVersion
) {}
