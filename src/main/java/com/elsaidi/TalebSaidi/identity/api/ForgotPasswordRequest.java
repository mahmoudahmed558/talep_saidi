package com.elsaidi.TalebSaidi.identity.api;

import com.elsaidi.TalebSaidi.identity.domain.PhoneNormalizer;

/**
 * Request DTO for initiating an OTP-based password recovery flow (ID-013).
 */
public record ForgotPasswordRequest(
        @EgyptianPhone
        String phone
) {
    @Override
    public String toString() {
        return "ForgotPasswordRequest{phone='" + PhoneNormalizer.maskSafe(phone) + "'}";
    }
}
