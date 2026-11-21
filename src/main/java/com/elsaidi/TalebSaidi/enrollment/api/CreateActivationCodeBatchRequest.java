package com.elsaidi.TalebSaidi.enrollment.api;

import com.elsaidi.TalebSaidi.enrollment.domain.ActivationCodeBatch;
import com.elsaidi.TalebSaidi.enrollment.domain.ActivationCodeGenerator;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

/**
 * Request payload for a teacher to generate a batch of single-use activation codes for one of their courses (ENR-002).
 */
public record CreateActivationCodeBatchRequest(
        @NotNull(message = "courseId is required")
        UUID courseId,

        @NotNull(message = "quantity is required")
        @Min(value = ActivationCodeGenerator.MIN_QUANTITY, message = "quantity must be at least 1")
        @Max(value = ActivationCodeGenerator.MAX_QUANTITY, message = "quantity cannot exceed 10000")
        Integer quantity,

        Instant expiresAt,

        @Size(max = ActivationCodeBatch.MAX_NOTE_LENGTH, message = "note cannot exceed 200 characters")
        String note
) {
}
