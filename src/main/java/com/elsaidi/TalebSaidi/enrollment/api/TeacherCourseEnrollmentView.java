package com.elsaidi.TalebSaidi.enrollment.api;

import com.elsaidi.TalebSaidi.enrollment.domain.EnrollmentSource;
import com.elsaidi.TalebSaidi.enrollment.domain.EnrollmentStatus;

import java.time.Instant;
import java.util.UUID;

public record TeacherCourseEnrollmentView(
        UUID id,
        UUID studentId,
        String studentFullName,
        String studentPhoneMasked,
        UUID courseId,
        EnrollmentSource source,
        EnrollmentStatus status,
        Instant startsAt,
        Instant expiresAt,
        boolean active,
        Instant createdAt
) {
}
