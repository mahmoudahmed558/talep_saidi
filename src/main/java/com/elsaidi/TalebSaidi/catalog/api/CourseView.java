package com.elsaidi.TalebSaidi.catalog.api;

import com.elsaidi.TalebSaidi.catalog.domain.CourseGradeLevel;
import com.elsaidi.TalebSaidi.catalog.domain.CourseStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * Authoring & management projection of a {@code Course} including owning teacher's subject (CAT-001).
 */
public record CourseView(
        UUID id,
        UUID teacherId,
        String subject,
        String title,
        String slug,
        String description,
        CourseGradeLevel gradeLevel,
        String coverKey,
        int priceMinor,
        String currency,
        CourseStatus status,
        UUID createdBy,
        UUID approvedBy,
        String reviewNote,
        Instant publishedAt,
        Instant createdAt,
        Instant updatedAt,
        long version
) {
}
