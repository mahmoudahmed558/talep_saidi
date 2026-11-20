package com.elsaidi.TalebSaidi.catalog.api;

import jakarta.validation.constraints.NotEmpty;

import java.util.List;
import java.util.UUID;

public record ReorderLearningPathCoursesRequest(
        @NotEmpty(message = "Ordered course IDs list must not be empty")
        List<UUID> orderedCourseIds
) {
}
