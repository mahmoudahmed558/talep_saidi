package com.elsaidi.TalebSaidi.catalog.application;

import java.util.UUID;

/**
 * Decoupled public cross-module DTO representing a published lesson inside a visible section of a published course
 * (ArchUnit-safe gateway DTO for {@code learning} module, LRN-001).
 */
public record PublishedLessonSummaryDto(
        UUID lessonId,
        UUID courseId,
        UUID sectionId,
        String title,
        int sortOrder,
        boolean freePreview,
        Integer maxViews,
        Integer durationSec
) {
}
