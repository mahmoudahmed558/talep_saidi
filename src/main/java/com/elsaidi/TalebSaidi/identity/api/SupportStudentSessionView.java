package com.elsaidi.TalebSaidi.identity.api;

import java.time.Instant;
import java.util.UUID;

/**
 * Redacted view of a student's active session, registered devices count, and lockout status (ADM-004).
 * Never exposes raw session UUID or security tokens to support personnel.
 */
public record SupportStudentSessionView(
        UUID studentId,
        String maskedPhone,
        boolean hasActiveSession,
        long activeDevicesCount,
        int failedLoginCount,
        boolean isLocked,
        Instant lockedUntil
) {
}
