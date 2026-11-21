package com.elsaidi.TalebSaidi.review.application;

import com.elsaidi.TalebSaidi.common.audit.ContentReviewEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Subscribes to cross-module {@link ContentReviewEvent} notifications and records every
 * publishing workflow transition into {@code content_reviews} inside the active transaction (CAT-006).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ContentReviewEventListener {

    private final ContentReviewWriter contentReviewWriter;

    @EventListener
    public void onContentReview(ContentReviewEvent event) {
        contentReviewWriter.write(event);
        log.info("CONTENT_REVIEW entityType={} entityId={} action={} actorId={}",
                event.entityType(), event.entityId(), event.action(), event.actorId());
    }
}
