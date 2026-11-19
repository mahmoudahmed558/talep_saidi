package com.elsaidi.TalebSaidi.identity.api;

import com.elsaidi.TalebSaidi.identity.domain.GradeLevel;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.identity.domain.UserStatus;

import java.util.UUID;

/**
 * Public response DTO returned upon initiating student registration (ID-005).
 * Indicates the account is created in {@link UserStatus#PENDING} state and awaits OTP verification.
 */
public record StudentRegistrationResponse(
        UUID userId,
        String phone,
        String maskedPhone,
        String fullName,
        UserRole role,
        UserStatus status,
        GradeLevel gradeLevel,
        String governorate,
        String maskedParentPhone,
        OtpDeliveryView otpDelivery
) {
}
