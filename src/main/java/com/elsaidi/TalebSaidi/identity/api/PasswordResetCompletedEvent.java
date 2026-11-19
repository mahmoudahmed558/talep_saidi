package com.elsaidi.TalebSaidi.identity.api;

import java.time.Instant;
import java.util.UUID;

/**
 * Public domain event published by the {@code identity} module upon a completed OTP password reset (ID-013).
 * Consumed asynchronously/synchronously by the {@code notification} module without coupling {@code identity}
 * to {@code notification} internals.
 */
public record PasswordResetCompletedEvent(
        UUID userId,
        String maskedPhone,
        Instant occurredAt,
        int revokedRefreshTokens,
        int revokedDevices,
        String clientIp
) {
}
