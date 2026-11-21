package com.elsaidi.TalebSaidi.enrollment.api;

import java.time.Instant;
import java.util.UUID;

/**
 * Read-only summary view for an existing activation code batch (ENR-002).
 * Intentionally omits plaintext codes and hashes ("لا تعاود إظهار الكود بعد التصدير").
 */
public record ActivationCodeBatchSummaryView(
        UUID id,
        UUID teacherId,
        UUID courseId,
        String courseTitle,
        int quantity,
        Instant expiresAt,
        String note,
        Instant createdAt,
        long newCount,
        long usedCount,
        long revokedCount
) {
}
