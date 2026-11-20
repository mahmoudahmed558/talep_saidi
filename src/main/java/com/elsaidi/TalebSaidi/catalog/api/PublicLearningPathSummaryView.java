package com.elsaidi.TalebSaidi.catalog.api;

import java.time.Instant;
import java.util.UUID;

public record PublicLearningPathSummaryView(
        UUID id,
        String title,
        String description,
        UUID teacherId,
        String teacherName,
        String teacherSlug,
        String subject,
        int coursesCount,
        Instant createdAt
) {
}
