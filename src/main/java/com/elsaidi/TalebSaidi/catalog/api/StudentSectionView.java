package com.elsaidi.TalebSaidi.catalog.api;

import java.util.List;
import java.util.UUID;

/**
 * Section view inside student syllabus containing ordered published lessons (CAT-007).
 */
public record StudentSectionView(
        UUID id,
        String title,
        int sortOrder,
        List<StudentLessonSummaryView> lessons
) {
}
