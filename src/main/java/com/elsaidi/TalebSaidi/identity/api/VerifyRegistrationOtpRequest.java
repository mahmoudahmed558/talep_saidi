package com.elsaidi.TalebSaidi.identity.api;

import com.elsaidi.TalebSaidi.identity.domain.PhoneNormalizer;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Request DTO for verifying a student's registration OTP code and activating the account (ID-005).
 */
public record VerifyRegistrationOtpRequest(
        @EgyptianPhone
        String phone,

        @NotBlank(message = "كود التحقق مطلوب")
        @Size(min = 4, max = 10, message = "كود التحقق غير صالح")
        String code
) {
    @Override
    public String toString() {
        return "VerifyRegistrationOtpRequest{" +
                "phone='" + PhoneNormalizer.maskSafe(phone) + '\'' +
                ", code='******'" +
                '}';
    }
}
