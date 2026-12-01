package com.elsaidi.TalebSaidi.catalog.api;

import com.elsaidi.TalebSaidi.catalog.domain.CourseGradeLevel;
import com.elsaidi.TalebSaidi.catalog.domain.CourseStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * Super Admin global course oversight row differentiating administrative emergency suspension
 * from owner archival (Wave 07 — ISS-01).
 */
public record AdminCourseOversightView(
        UUID courseId,
        UUID teacherId,
        String teacherDisplayName,
        String title,
        String slug,
        CourseGradeLevel gradeLevel,
        CourseStatus status,
        boolean adminSuspended,
        Instant adminSuspendedAt,
        String adminSuspendReason,
        long lessonsCount,
        long activeEnrollmentsCount,
        Instant createdAt,
        Instant updatedAt
) {
}
