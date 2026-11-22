package com.elsaidi.TalebSaidi.enrollment.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Mandatory operational reason payload for enrollment lifecycle actions (suspend, reactivate, revoke — ENR-005).
 */
public record EnrollmentActionRequest(
        @NotBlank(message = "reason is required")
        @Size(min = 3, max = 500, message = "reason must be between 3 and 500 characters")
        String reason
) {
}
