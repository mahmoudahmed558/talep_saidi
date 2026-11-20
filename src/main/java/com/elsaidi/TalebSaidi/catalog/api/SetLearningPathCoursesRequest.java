package com.elsaidi.TalebSaidi.catalog.api;

import jakarta.validation.constraints.NotNull;

import java.util.List;
import java.util.UUID;

public record SetLearningPathCoursesRequest(
        @NotNull(message = "Course IDs list must not be null")
        List<UUID> courseIds
) {
}
