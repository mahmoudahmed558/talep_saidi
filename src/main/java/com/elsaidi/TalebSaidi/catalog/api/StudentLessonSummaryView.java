package com.elsaidi.TalebSaidi.catalog.api;

import java.util.UUID;

/**
 * Summary view of a lesson in a student syllabus with lock indicator (CAT-007, S-03).
 */
public record StudentLessonSummaryView(
        UUID id,
        String title,
        Integer durationSec,
        boolean freePreview,
        int sortOrder,
        boolean locked
) {
}
