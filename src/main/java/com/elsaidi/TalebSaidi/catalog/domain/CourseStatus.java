package com.elsaidi.TalebSaidi.catalog.domain;

/**
 * Content publishing lifecycle mapped to {@code courses.status} in V002__catalog.sql (BR-02).
 */
public enum CourseStatus {
    DRAFT,
    PENDING_REVIEW,
    REJECTED,
    PUBLISHED,
    ARCHIVED
}
