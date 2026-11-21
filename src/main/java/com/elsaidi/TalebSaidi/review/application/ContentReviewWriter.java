package com.elsaidi.TalebSaidi.review.application;

import com.elsaidi.TalebSaidi.common.audit.ContentReviewEvent;

/**
 * Persistence SPI for writing immutable workflow transitions into {@code content_reviews}.
 */
public interface ContentReviewWriter {

    void write(ContentReviewEvent event);
}
