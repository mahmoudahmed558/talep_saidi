package com.elsaidi.TalebSaidi.media.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Mandatory operational reason payload for Super Admin media reconciliation requests (Wave 07 — ISS-01).
 */
public record AdminMediaReasonRequest(
        @NotBlank(message = "Administrative reason is required")
        @Size(min = 5, max = 500, message = "Administrative reason must be between 5 and 500 characters")
        String reason
) {
}
