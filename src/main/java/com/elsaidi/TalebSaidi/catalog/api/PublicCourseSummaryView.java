package com.elsaidi.TalebSaidi.catalog.api;

import com.elsaidi.TalebSaidi.catalog.domain.CourseGradeLevel;

import java.time.Instant;
import java.util.UUID;

public record PublicCourseSummaryView(
        UUID id,
        String title,
        String slug,
        String description,
        CourseGradeLevel gradeLevel,
        String coverKey,
        int priceMinor,
        String currency,
        String priceFormatted,
        Instant publishedAt,
        UUID teacherId,
        String teacherName,
        String teacherSlug,
        String subject
) {
}
