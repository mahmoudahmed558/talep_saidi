package com.elsaidi.TalebSaidi.common.audit;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Lightweight event publisher in {@code common.audit} enabling {@code catalog} and {@code assessment}
 * to record immutable content workflow transitions into {@code content_reviews} via {@code review}
 * without introducing cross-module repository dependencies (CAT-006).
 */
@Component
public class ContentReviewTrailPublisher {

    private final ApplicationEventPublisher eventPublisher;

    public ContentReviewTrailPublisher(ApplicationEventPublisher eventPublisher) {
        this.eventPublisher = Objects.requireNonNull(eventPublisher, "eventPublisher must not be null");
    }

    public void publish(
            String entityType,
            UUID entityId,
            String action,
            UUID actorId,
            String note,
            Instant occurredAt) {
        eventPublisher.publishEvent(new ContentReviewEvent(
                Objects.requireNonNull(entityType, "entityType must not be null"),
                Objects.requireNonNull(entityId, "entityId must not be null"),
                Objects.requireNonNull(action, "action must not be null"),
                Objects.requireNonNull(actorId, "actorId must not be null"),
                note,
                occurredAt != null ? occurredAt : Instant.now()
        ));
    }
}
