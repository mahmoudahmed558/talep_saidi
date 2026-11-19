package com.elsaidi.TalebSaidi.identity.api;

import com.elsaidi.TalebSaidi.identity.domain.GradeLevel;
import com.elsaidi.TalebSaidi.identity.domain.PhoneNormalizer;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Request DTO for Student registration (ID-005, D-006, D-007).
 * Enforces Egyptian mobile phone validation, full name, password length, grade level, and governorate.
 */
public record StudentRegistrationRequest(
        @EgyptianPhone
        String phone,

        @NotBlank(message = "الاسم بالكامل مطلوب")
        @Size(min = 3, max = 120, message = "يجب أن يتراوح الاسم بين 3 و120 حرفاً")
        String fullName,

        @NotBlank(message = "كلمة المرور مطلوبة")
        @Size(min = 8, max = 72, message = "يجب أن تتكون كلمة المرور من 8 إلى 72 حرفاً")
        String password,

        @NotNull(message = "الصف الدراسي مطلوب")
        GradeLevel gradeLevel,

        @NotBlank(message = "المحافظة مطلوبة")
        @Size(min = 2, max = 40, message = "اسم المحافظة يجب أن يتراوح بين 2 و40 حرفاً")
        String governorate,

        @EgyptianPhone(required = false)
        String parentPhone,

        @Email(message = "صيغة البريد الإلكتروني غير صحيحة")
        @Size(max = 254, message = "البريد الإلكتروني طويل جداً")
        String email
) {
    @Override
    public String toString() {
        return "StudentRegistrationRequest{" +
                "phone='" + PhoneNormalizer.maskSafe(phone) + '\'' +
                ", fullName='" + fullName + '\'' +
                ", password='********'" +
                ", gradeLevel=" + gradeLevel +
                ", governorate='" + governorate + '\'' +
                ", parentPhone='" + (parentPhone != null ? PhoneNormalizer.maskSafe(parentPhone) : "null") + '\'' +
                '}';
    }
}
