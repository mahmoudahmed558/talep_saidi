package com.elsaidi.TalebSaidi.platform.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record UpdateLookupRequest(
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
