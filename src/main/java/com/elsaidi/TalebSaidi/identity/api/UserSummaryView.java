package com.elsaidi.TalebSaidi.identity.api;

import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.identity.domain.UserStatus;

import java.util.UUID;

/**
 * Minimal cross-module user summary exposing masked phone, display name, and avatar key without PII leaks (TEN-005).
 */
public record UserSummaryView(
        UUID id,
        String fullName,
        String maskedPhone,
        UserRole role,
        UserStatus status,
        String avatarKey
) {
    public UserSummaryView(
            UUID id,
            String fullName,
            String maskedPhone,
            UserRole role,
            UserStatus status
    ) {
        this(id, fullName, maskedPhone, role, status, null);
    }
}
