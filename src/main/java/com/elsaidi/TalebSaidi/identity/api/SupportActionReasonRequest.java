package com.elsaidi.TalebSaidi.identity.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Mandatory reason payload for stateful support triage actions (TEN-007).
 */
public record SupportActionReasonRequest(
        @NotBlank(message = "Operational reason is required for support audit logging")
        @Size(min = 5, max = 300, message = "Reason must be between 5 and 300 characters")
        String reason
) {
}
