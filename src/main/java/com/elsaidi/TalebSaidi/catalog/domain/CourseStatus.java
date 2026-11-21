package com.elsaidi.TalebSaidi.catalog.domain;

/**
 * Content publishing lifecycle states shared across {@code courses}, {@code lessons}, and
 * {@code learning_paths} (V002__catalog.sql + V011__lessons_and_content_workflow.sql, CAT-006, BR-02).
 *
 * <p>Note: {@link #PENDING_REVIEW} is the canonical database enum value corresponding to {@code IN_REVIEW}
 * in the workflow specification, preserving backward compatibility with V002 schema constraints and indexes.</p>
 */
public enum CourseStatus {
    DRAFT,
    PENDING_REVIEW,
    APPROVED,
    REJECTED,
    PUBLISHED,
    ARCHIVED
}
