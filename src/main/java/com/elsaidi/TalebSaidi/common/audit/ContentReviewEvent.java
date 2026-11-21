package com.elsaidi.TalebSaidi.common.audit;

import java.time.Instant;
import java.util.UUID;

/**
 * Immutable cross-module event emitted on every content publishing workflow transition
 * ({@code SUBMIT, APPROVE, REJECT, PUBLISH, ARCHIVE, RESTORE}) for persistence in {@code content_reviews}
 * (CAT-006, V005__platform.sql, BR-02).
 */
public record ContentReviewEvent(
        String entityType,
        UUID entityId,
        String action,
        UUID actorId,
        String note,
        Instant occurredAt
) {
}
