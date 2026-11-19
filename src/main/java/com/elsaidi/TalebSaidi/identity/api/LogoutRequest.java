package com.elsaidi.TalebSaidi.identity.api;

import java.util.UUID;

/**
 * Request DTO for idempotent session and refresh token logout (ID-006).
 */
public record LogoutRequest(
        UUID userId,
        UUID sessionId
) {
}
