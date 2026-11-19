package com.elsaidi.TalebSaidi.common.security;

import java.util.UUID;

/**
 * Authenticated principal extracted from a verified access token. Carries only the minimal identity
 * claims (no PII, no secrets). {@code role} is the platform role name (e.g. STUDENT, TEACHER).
 */
public record AuthenticatedUser(UUID userId, String role, UUID sessionId) {
}
