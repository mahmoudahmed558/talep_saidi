package com.elsaidi.TalebSaidi.identity.application;

import java.time.Instant;
import java.util.UUID;

/**
 * Verified, minimal set of access token claims (no PII, no secrets).
 */
public record JwtClaims(
        UUID userId,
        String role,
        UUID sessionId,
        String tokenId,
        Instant issuedAt,
        Instant expiresAt
) {
}
