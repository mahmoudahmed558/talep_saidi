package com.elsaidi.TalebSaidi.catalog.api;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record AddCourseToPathRequest(
        @NotNull(message = "Course ID must not be null")
        UUID courseId
) {
}
