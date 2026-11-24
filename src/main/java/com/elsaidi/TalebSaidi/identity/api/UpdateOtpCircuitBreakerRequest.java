package com.elsaidi.TalebSaidi.identity.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Super Admin command to open or close the emergency OTP SMS circuit breaker (AD-05).
 */
public record UpdateOtpCircuitBreakerRequest(
        @NotNull(message = "open flag is required")
        Boolean open,

        @NotBlank(message = "Operational reason is required")
        @Size(min = 5, max = 500, message = "Reason must be between 5 and 500 characters")
        String reason
) {
}
