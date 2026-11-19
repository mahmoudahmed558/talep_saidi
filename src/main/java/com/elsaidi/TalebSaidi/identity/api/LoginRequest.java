package com.elsaidi.TalebSaidi.identity.api;

import com.elsaidi.TalebSaidi.identity.domain.PhoneNormalizer;
import jakarta.validation.constraints.NotBlank;

/**
 * Request DTO for user authentication via Egyptian mobile phone and password (ID-006).
 */
public record LoginRequest(
        @EgyptianPhone
        String phone,

        @NotBlank(message = "كلمة المرور مطلوبة")
        String password
) {
    @Override
    public String toString() {
        return "LoginRequest{" +
                "phone='" + PhoneNormalizer.maskSafe(phone) + '\'' +
                ", password='********'" +
                '}';
    }
}
