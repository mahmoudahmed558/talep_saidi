package com.elsaidi.TalebSaidi.catalog.api;

import java.time.Instant;
import java.util.UUID;

public record CourseSectionView(
        UUID id,
        UUID courseId,
        String title,
        int sortOrder,
        boolean hidden,
        Instant createdAt
) {
}
