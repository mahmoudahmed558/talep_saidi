package com.elsaidi.TalebSaidi.enrollment.application;

import lombok.Getter;

/**
 * Access evaluation outcome returned by {@link EnrollmentAccessPolicy} (ENR-001, BR-01).
 */
@Getter
public enum EnrollmentAccessDecision {
    GRANTED(true, "Active course enrollment verified"),
    NOT_ENROLLED(false, "Active course enrollment is required to access this content"),
    SUSPENDED(false, "Course enrollment is suspended"),
    REVOKED(false, "Course enrollment has been revoked by teacher"),
    EXPIRED(false, "Course enrollment has expired"),
    NOT_STARTED_YET(false, "Course enrollment starts in the future");

    private final boolean allowed;
    private final String description;

    EnrollmentAccessDecision(boolean allowed, String description) {
        this.allowed = allowed;
        this.description = description;
    }
}
