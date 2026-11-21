package com.elsaidi.TalebSaidi.enrollment.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Request payload for a student to redeem a single-use activation code (ENR-003, BR-05).
 * {@link #toString()} redacts the plaintext code so it never appears in logs.
 */
public record RedeemActivationCodeRequest(
        @NotBlank(message = "Activation code is required")
        @Size(max = 64, message = "Activation code is too long")
        String code
) {
    @Override
    public String toString() {
        return "RedeemActivationCodeRequest{code='[REDACTED]'}";
    }
}
