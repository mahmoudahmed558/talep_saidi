package com.elsaidi.TalebSaidi.identity.api;

import com.elsaidi.TalebSaidi.identity.domain.PhoneNormalizer;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Request DTO for completing password recovery using a valid {@code RESET_PASSWORD} OTP challenge (ID-013).
 */
public record ResetPasswordRequest(
        @EgyptianPhone
        String phone,

        @NotBlank(message = "كود التحقق مطلوب")
        @Size(min = 4, max = 10, message = "كود التحقق غير صالح")
        String code,

        @NotBlank(message = "كلمة المرور الجديدة مطلوبة")
        @Size(min = 8, max = 72, message = "يجب أن تتكون كلمة المرور الجديدة من 8 إلى 72 حرفاً")
        String newPassword
) {
    @Override
    public String toString() {
        return "ResetPasswordRequest{" +
                "phone='" + PhoneNormalizer.maskSafe(phone) + '\'' +
                ", code='******'" +
                ", newPassword='********'" +
                '}';
    }
}
