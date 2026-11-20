package com.elsaidi.TalebSaidi.catalog.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record PublicLearningPathDetailView(
        UUID id,
        String title,
        String description,
        UUID teacherId,
        String teacherName,
        String teacherSlug,
        String subject,
        String teacherBio,
        List<PublicCourseSummaryView> courses,
        Instant createdAt
) {
}
