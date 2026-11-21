package com.elsaidi.TalebSaidi.catalog.api;

import java.util.List;
import java.util.UUID;

/**
 * Public view of a visible course section containing its published lessons (CAT-005, CAT-007).
 */
public record PublicSectionView(
        UUID id,
        String title,
        int sortOrder,
        List<PublicLessonSummaryView> lessons
) {
    public PublicSectionView(UUID id, String title, int sortOrder) {
        this(id, title, sortOrder, List.of());
    }
}
