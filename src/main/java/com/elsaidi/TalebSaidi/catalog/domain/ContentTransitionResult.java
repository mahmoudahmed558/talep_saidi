package com.elsaidi.TalebSaidi.catalog.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * Immutable audit record returned by {@link ContentPublishingStateMachine} capturing the exact actor,
 * timestamp, note, and state change of every validated workflow transition (CAT-006 DoD).
 */
public record ContentTransitionResult(
        CourseStatus fromStatus,
        ContentWorkflowAction action,
        CourseStatus toStatus,
        UUID actorId,
        Instant occurredAt,
        String note
) {
}
