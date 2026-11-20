package com.elsaidi.TalebSaidi.catalog.api;

import com.elsaidi.TalebSaidi.catalog.domain.CourseStatus;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record TeacherLearningPathView(
        UUID id,
        UUID teacherId,
        String title,
        String description,
        CourseStatus status,
        UUID createdBy,
        List<LearningPathCourseItemView> courses,
        Instant createdAt,
        Instant updatedAt,
        Long version
) {
}
