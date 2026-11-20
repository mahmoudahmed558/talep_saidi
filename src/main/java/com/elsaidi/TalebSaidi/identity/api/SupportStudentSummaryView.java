package com.elsaidi.TalebSaidi.identity.api;

import com.elsaidi.TalebSaidi.identity.domain.GradeLevel;
import com.elsaidi.TalebSaidi.identity.domain.UserStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * Strictly redacted student summary view for {@code SUPPORT} personnel (TEN-007).
 * Intentionally omits {@code passwordHash}, {@code activeSessionId}, tokens, and raw unmasked phone.
 */
public record SupportStudentSummaryView(
        UUID userId,
        String fullName,
        String maskedPhone,
        UserStatus status,
        GradeLevel gradeLevel,
        String governorate,
        Instant phoneVerifiedAt,
        boolean activeSessionPresent,
        long activeDeviceCount,
        Instant lockedUntil,
        Instant createdAt
) {
}
