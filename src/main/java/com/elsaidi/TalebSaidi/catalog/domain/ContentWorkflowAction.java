package com.elsaidi.TalebSaidi.catalog.domain;

/**
 * Explicit publishing workflow actions matching {@code content_reviews.action} in V005__platform.sql (CAT-006).
 */
public enum ContentWorkflowAction {
    SUBMIT("SUBMITTED_FOR_REVIEW"),
    APPROVE("APPROVED"),
    REJECT("REJECTED"),
    PUBLISH("PUBLISHED"),
    ARCHIVE("ARCHIVED"),
    RESTORE("RESTORED_TO_DRAFT");

    private final String auditEventSuffix;

    ContentWorkflowAction(String auditEventSuffix) {
        this.auditEventSuffix = auditEventSuffix;
    }

    /**
     * Canonical past-tense suffix for {@code audit_log.action} (e.g. {@code COURSE_ARCHIVED}, {@code COURSE_RESTORED_TO_DRAFT}).
     */
    public String auditEventSuffix() {
        return auditEventSuffix;
    }
}
