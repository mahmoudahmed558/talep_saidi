package com.elsaidi.TalebSaidi.identity.api;

import com.elsaidi.TalebSaidi.identity.domain.PhoneNormalizer;

/**
 * Request DTO for resending the registration OTP to a pending student account (ID-005).
 */
public record ResendRegistrationOtpRequest(
        @EgyptianPhone
        String phone
) {
    @Override
    public String toString() {
        return "ResendRegistrationOtpRequest{" +
                "phone='" + PhoneNormalizer.maskSafe(phone) + '\'' +
                '}';
    }
}
