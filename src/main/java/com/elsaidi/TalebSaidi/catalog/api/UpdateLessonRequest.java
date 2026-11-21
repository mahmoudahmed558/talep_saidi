package com.elsaidi.TalebSaidi.catalog.api;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

import java.util.UUID;

/**
 * Request payload to update a DRAFT or REJECTED lesson (CAT-003).
 */
public record UpdateLessonRequest(
        @Size(min = 2, max = 200, message = "Lesson title must be between 2 and 200 characters")
        String title,

        @Size(max = 5000, message = "Lesson description cannot exceed 5000 characters")
        String description,

        Boolean freePreview,

        @Min(value = 1, message = "maxViews must be at least 1 when provided")
        Integer maxViews,

        Boolean clearMaxViews,

        UUID videoAssetId,

        Boolean clearVideoAsset,

        Long version
) {
}
