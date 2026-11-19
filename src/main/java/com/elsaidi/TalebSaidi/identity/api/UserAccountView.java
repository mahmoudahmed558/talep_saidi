package com.elsaidi.TalebSaidi.identity.api;

import com.elsaidi.TalebSaidi.identity.domain.GradeLevel;
import com.elsaidi.TalebSaidi.identity.domain.PhoneNormalizer;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.identity.domain.UserStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * Public read projection of an account exposed across module boundaries.
 * Intentionally omits sensitive internals (e.g., passwordHash, failedLoginCount)
 * and carries no dependency on JPA entities.
 */
public record UserAccountView(
        UUID id,
        String phone,
        String email,
        String fullName,
        UserRole role,
        UserStatus status,
        Instant phoneVerifiedAt,
        Instant createdAt,
        Instant updatedAt,
        StudentProfileView studentProfile
) {
    /**
     * Returns the PII-masked phone number for safe rendering in public UI or logging (D-012, D-018).
     */
    public String maskedPhone() {
        return PhoneNormalizer.maskSafe(phone);
    }

    public record StudentProfileView(
            GradeLevel gradeLevel,
            String governorate,
            String parentPhone
    ) {
        public String maskedParentPhone() {
            return PhoneNormalizer.maskSafe(parentPhone);
        }
    }
}
