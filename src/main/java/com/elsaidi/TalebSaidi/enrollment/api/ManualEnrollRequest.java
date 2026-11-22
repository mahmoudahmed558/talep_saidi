package com.elsaidi.TalebSaidi.enrollment.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

/**
 * Request to manually grant (or re-grant) a student enrollment in a teacher's course (ENR-001, ENR-005).
 */
public record ManualEnrollRequest(
        @NotNull(message = "studentId is required")
        UUID studentId,
        Instant startsAt,
        Instant expiresAt,
        @NotBlank(message = "reason is required")
        @Size(min = 3, max = 500, message = "reason must be between 3 and 500 characters")
        String reason
) {
}
