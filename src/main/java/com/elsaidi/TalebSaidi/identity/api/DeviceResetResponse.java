package com.elsaidi.TalebSaidi.identity.api;

import java.time.Instant;
import java.util.UUID;

/**
 * Response returned when an administrator or support agent resets a user's registered devices (ID-010).
 */
public record DeviceResetResponse(
        UUID targetUserId,
        int revokedDevicesCount,
        int revokedRefreshTokensCount,
        Instant resetAt
) {
}
