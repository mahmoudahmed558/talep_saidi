package com.elsaidi.TalebSaidi.identity.api;

import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.identity.domain.UserStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * Masked Super Admin governance projection of any platform user across all roles (Wave 07 — ISS-01).
 * Raw phone numbers and unmasked emails are never exposed in list views.
 */
public record AdminUserGovernanceView(
        UUID userId,
        String fullName,
        String maskedPhone,
        String maskedEmail,
        UserRole role,
        UserStatus status,
        boolean hasActiveSession,
        boolean locked,
        Instant lockedUntil,
        int failedLoginCount,
        Instant phoneVerifiedAt,
        Instant createdAt,
        Instant updatedAt
) {
}
