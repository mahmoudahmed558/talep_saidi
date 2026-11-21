package com.elsaidi.TalebSaidi.enrollment.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * One-time creation response for an activation code batch (ENR-002).
 *
 * <p><strong>Security invariant:</strong> Plaintext {@code codes} are returned ONCE at creation time and are
 * never stored in the database or re-displayed on subsequent GET queries. {@link #toString()} redacts codes
 * so plaintext values can never leak into logs.</p>
 */
public record CreatedActivationCodeBatchView(
        UUID id,
        UUID teacherId,
        UUID courseId,
        String courseTitle,
        int quantity,
        Instant expiresAt,
        String note,
        Instant createdAt,
        boolean codesShownOnce,
        List<String> codes
) {
    @Override
    public String toString() {
        return "CreatedActivationCodeBatchView{"
                + "id=" + id
                + ", teacherId=" + teacherId
                + ", courseId=" + courseId
                + ", quantity=" + quantity
                + ", expiresAt=" + expiresAt
                + ", createdAt=" + createdAt
                + ", codesShownOnce=" + codesShownOnce
                + ", codes='[REDACTED count=" + (codes != null ? codes.size() : 0) + "]'"
                + '}';
    }
}
