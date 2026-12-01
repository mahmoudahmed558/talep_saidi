package com.elsaidi.TalebSaidi.catalog.api;

import com.elsaidi.TalebSaidi.catalog.domain.LessonDeliveryType;

import java.util.UUID;

/**
 * Summary view of a lesson in a student syllabus with lock indicator, delivery mode, and thumbnail (CAT-007, Wave 04).
 */
public record StudentLessonSummaryView(
        UUID id,
        String title,
        LessonDeliveryType deliveryType,
        String thumbnailKey,
        Integer durationSec,
        boolean freePreview,
        int sortOrder,
        boolean locked
) {
    public StudentLessonSummaryView(
            UUID id,
            String title,
            Integer durationSec,
            boolean freePreview,
            int sortOrder,
            boolean locked
    ) {
        this(id, title, LessonDeliveryType.VIDEO, null, durationSec, freePreview, sortOrder, locked);
    }
}
