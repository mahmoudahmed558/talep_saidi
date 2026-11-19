package com.elsaidi.TalebSaidi.identity.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Request DTO for changing an active user's password (ID-007).
 */
public record ChangePasswordRequest(
        @NotBlank(message = "كلمة المرور الحالية مطلوبة")
        String currentPassword,

        @NotBlank(message = "كلمة المرور الجديدة مطلوبة")
        @Size(min = 8, max = 72, message = "يجب أن تتكون كلمة المرور الجديدة من 8 إلى 72 حرفاً")
        String newPassword
) {
    @Override
    public String toString() {
        return "ChangePasswordRequest{currentPassword='********', newPassword='********'}";
    }
}
