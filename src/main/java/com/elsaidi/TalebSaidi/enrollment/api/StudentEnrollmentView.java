package com.elsaidi.TalebSaidi.enrollment.api;

import com.elsaidi.TalebSaidi.catalog.domain.CourseGradeLevel;
import com.elsaidi.TalebSaidi.enrollment.domain.EnrollmentSource;
import com.elsaidi.TalebSaidi.enrollment.domain.EnrollmentStatus;

import java.time.Instant;
import java.util.UUID;

public record StudentEnrollmentView(
        UUID id,
        UUID courseId,
        String courseTitle,
        String courseSlug,
        String courseCoverKey,
        CourseGradeLevel courseGradeLevel,
        UUID teacherId,
        String teacherName,
        EnrollmentSource source,
        EnrollmentStatus status,
        Instant startsAt,
        Instant expiresAt,
        boolean active,
        Instant createdAt
) {
}
