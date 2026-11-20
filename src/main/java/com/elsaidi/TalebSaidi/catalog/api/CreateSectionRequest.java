package com.elsaidi.TalebSaidi.catalog.api;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateSectionRequest(
        @NotBlank(message = "Section title must not be blank")
        @Size(max = 200, message = "Section title cannot exceed 200 characters")
        String title,

        @Min(value = 0, message = "sortOrder cannot be negative")
        Integer sortOrder
) {
}
