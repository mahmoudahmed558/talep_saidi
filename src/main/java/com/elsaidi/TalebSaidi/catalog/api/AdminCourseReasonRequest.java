package com.elsaidi.TalebSaidi.catalog.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Mandatory administrative reason payload for Super Admin course governance actions (Wave 07 — ISS-01).
 */
public record AdminCourseReasonRequest(
        @NotBlank(message = "Administrative reason is required")
        @Size(min = 5, max = 500, message = "Administrative reason must be between 5 and 500 characters")
        String reason
) {
}
