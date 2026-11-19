package com.elsaidi.TalebSaidi.identity.api;

import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.identity.domain.UserStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * Public response DTO returned upon successful authentication (ID-006).
 */
public record LoginResponse(
        UUID userId,
        UUID sessionId,
        String phone,
        String maskedPhone,
        String fullName,
        UserRole role,
        UserStatus status,
        Instant loginAt
) {
}
