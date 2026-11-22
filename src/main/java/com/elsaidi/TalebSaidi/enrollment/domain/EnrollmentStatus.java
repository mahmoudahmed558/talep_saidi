package com.elsaidi.TalebSaidi.enrollment.domain;

/**
 * Lifecycle status of a student's course enrollment (V003__enrollment_learning.sql, ENR-001).
 *
 * <ul>
 *   <li>{@link #ACTIVE} - Active enrollment eligible for content access within the date window.</li>
 *   <li>{@link #SUSPENDED} - Enrollment is temporarily suspended by teacher/admin and can be reactivated (BR-13).</li>
 *   <li>{@link #EXPIRED} - Enrollment validity period has ended.</li>
 *   <li>{@link #REVOKED} - Enrollment is permanently revoked by teacher; access immediately denied and requires explicit re-grant (ENR-005).</li>
 * </ul>
 */
public enum EnrollmentStatus {
    ACTIVE,
    SUSPENDED,
    EXPIRED,
    REVOKED
}
