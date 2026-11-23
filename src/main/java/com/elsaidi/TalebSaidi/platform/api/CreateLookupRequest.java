package com.elsaidi.TalebSaidi.platform.api;

import com.elsaidi.TalebSaidi.platform.domain.LookupCategory;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CreateLookupRequest(
        @NotNull(message = "Category must not be null")
        LookupCategory category,

        @NotBlank(message = "Lookup code must not be blank")
        @Size(max = 60, message = "Lookup code cannot exceed 60 characters")
        String code,

        @NotBlank(message = "Arabic name must not be blank")
        @Size(max = 120, message = "Arabic name cannot exceed 120 characters")
        String nameAr,

        @Size(max = 120, message = "English name cannot exceed 120 characters")
        String nameEn,

        int sortOrder,

        boolean active,

        String metadata
) {
}
