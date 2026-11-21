package com.elsaidi.TalebSaidi.catalog.api;

import java.util.UUID;

/**
 * Publicly visible lesson summary shown in public course syllabus (CAT-005, CAT-007, BR-01).
 * Carries no private media tokens or internal asset identifiers.
 */
public record PublicLessonSummaryView(
        UUID id,
        String title,
        Integer durationSec,
        boolean freePreview,
        int sortOrder
) {
}
