package com.elsaidi.TalebSaidi.catalog.api;

import jakarta.validation.constraints.NotEmpty;

import java.util.List;
import java.util.UUID;

/**
 * Atomic lesson reordering payload within a course section (CAT-003).
 */
public record ReorderLessonsRequest(
        @NotEmpty(message = "lessonIds must not be empty")
        List<UUID> lessonIds
) {
}
