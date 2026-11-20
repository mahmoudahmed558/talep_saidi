package com.elsaidi.TalebSaidi.catalog.api;

import com.elsaidi.TalebSaidi.catalog.domain.CourseGradeLevel;
import com.elsaidi.TalebSaidi.catalog.domain.CourseStatus;

import java.util.UUID;

public record LearningPathCourseItemView(
        UUID courseId,
        String title,
        String slug,
        CourseGradeLevel gradeLevel,
        int priceMinor,
        String currency,
        CourseStatus status,
        int sortOrder
) {
}
