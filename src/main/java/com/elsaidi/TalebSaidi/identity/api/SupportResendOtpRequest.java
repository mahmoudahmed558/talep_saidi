package com.elsaidi.TalebSaidi.identity.api;

import com.elsaidi.TalebSaidi.identity.domain.OtpPurpose;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Payload for support-initiated OTP resend obeying status, abuse-guard, and audit-reason policies (TEN-007).
 */
public record SupportResendOtpRequest(
        @NotNull(message = "OTP purpose is required")
        OtpPurpose purpose,

        @NotBlank(message = "Operational reason is required for support audit logging")
        @Size(min = 5, max = 300, message = "Reason must be between 5 and 300 characters")
        String reason
) {
}
