package com.elsaidi.TalebSaidi.review.api;

import java.time.Instant;
import java.util.UUID;

/**
 * Representation of an item awaiting teacher review in the Teacher Review Inbox (REV-002, Specs pp. 61-67).
 */
public record ReviewInboxItemView(
        String entityType,
        UUID entityId,
        String title,
        String status,
        UUID submittedBy,
        String submittedByName,
        Instant submittedAt,
        String submissionNote,
        UUID parentId,
        String parentTitle,
        Instant updatedAt
) {}
