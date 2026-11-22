package com.elsaidi.TalebSaidi.enrollment.api;

import com.elsaidi.TalebSaidi.enrollment.domain.EnrollmentSource;
import com.elsaidi.TalebSaidi.enrollment.domain.EnrollmentStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * Teacher-facing view of a student's course enrollment (ENR-001, ENR-005).
 * Always exposes masked phone numbers and latest administrative action metadata.
 */
public record TeacherCourseEnrollmentView(
        UUID id,
        UUID studentId,
        String studentFullName,
        String studentPhoneMasked,
        UUID courseId,
        String courseTitle,
        EnrollmentSource source,
        EnrollmentStatus status,
        Instant startsAt,
        Instant expiresAt,
        boolean active,
        String statusReason,
        Instant statusChangedAt,
        Instant createdAt
) {
}
