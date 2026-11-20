package com.elsaidi.TalebSaidi.catalog.api;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record MoveSectionRequest(
        @NotNull(message = "targetCourseId must not be null")
        UUID targetCourseId
) {
}
