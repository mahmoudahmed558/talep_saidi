package com.elsaidi.TalebSaidi.catalog.api;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;
import java.util.UUID;

public record ReorderSectionsRequest(
        @NotEmpty(message = "sectionIds must not be empty")
        List<@NotNull(message = "Section ID must not be null") UUID> sectionIds
) {
}
