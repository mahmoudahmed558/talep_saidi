package com.elsaidi.TalebSaidi.identity.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Mandatory operational/administrative reason envelope for sensitive Super Admin mutations (Wave 07 — ISS-01).
 */
public record AdminReasonRequest(
        @NotBlank(message = "Administrative reason is required")
        @Size(min = 5, max = 500, message = "Administrative reason must be between 5 and 500 characters")
        String reason
) {
}
