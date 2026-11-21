package com.elsaidi.TalebSaidi.catalog.application;

import com.elsaidi.TalebSaidi.catalog.domain.CourseGradeLevel;
import com.elsaidi.TalebSaidi.catalog.domain.CourseStatus;

import java.util.UUID;

/**
 * Cross-module DTO representing essential course metadata (ArchUnit safe).
 */
public record CourseSummaryDto(
        UUID id,
        UUID teacherId,
        String title,
        String slug,
        CourseStatus status,
        String coverKey,
        CourseGradeLevel gradeLevel,
        int priceMinor,
        String currency
) {
}
