package com.elsaidi.TalebSaidi.notification.domain;

/**
 * Standard catalog of platform notification event types (REV-004, Specs pp. 20, 67-68, 105).
 */
public enum NotificationType {
    // Enrollment events
    ENROLLMENT_ACTIVATED,
    ENROLLMENT_EXPIRING,

    // Security & Device events
    DEVICE_RESET,
    SECURITY_ALERT,

    // Assessment & Grading events
    ASSESSMENT_GRADED,
    SCORE_ADJUSTED,
    EXAM_AVAILABLE,
    HOMEWORK_ASSIGNED,

    // Communication & Platform announcements
    SYSTEM_ANNOUNCEMENT,
    COURSE_UPDATE,
    REVIEW_FEEDBACK
}
