package com.elsaidi.TalebSaidi.enrollment.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;

/**
 * Request to extend, shorten, or clear the expiration timestamp of an existing student enrollment (ENR-005).
 */
public record UpdateEnrollmentExpirationRequest(
        Instant expiresAt,
        @NotBlank(message = "reason is required")
        @Size(min = 3, max = 500, message = "reason must be between 3 and 500 characters")
        String reason
) {
}
