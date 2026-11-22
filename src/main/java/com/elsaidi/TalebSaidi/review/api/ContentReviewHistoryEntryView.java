package com.elsaidi.TalebSaidi.review.api;

import java.time.Instant;
import java.util.UUID;

/**
 * Immutable historical audit entry for a content review event (REV-003, Specs pp. 20, 61-67).
 */
public record ContentReviewHistoryEntryView(
        Long id,
        String entityType,
        UUID entityId,
        String action,
        UUID actorId,
        String actorName,
        String note,
        Instant createdAt
) {}
