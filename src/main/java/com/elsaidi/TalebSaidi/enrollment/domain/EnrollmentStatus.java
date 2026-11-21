package com.elsaidi.TalebSaidi.enrollment.domain;

/**
 * Lifecycle status of a student's course enrollment (V003__enrollment_learning.sql, ENR-001).
 *
 * <ul>
 *   <li>{@link #ACTIVE} - Active enrollment eligible for content access within the date window.</li>
 *   <li>{@link #SUSPENDED} - Enrollment is revoked or suspended by teacher/admin (BR-13).</li>
 *   <li>{@link #EXPIRED} - Enrollment validity period has ended.</li>
 * </ul>
 */
public enum EnrollmentStatus {
    ACTIVE,
    SUSPENDED,
    EXPIRED
}
