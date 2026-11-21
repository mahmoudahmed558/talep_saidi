package com.elsaidi.TalebSaidi.catalog.api;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Request payload to register a study attachment (PDF/handout/image) on a lesson (CAT-003).
 */
public record CreateLessonAttachmentRequest(
        @NotBlank(message = "fileKey is required")
        @Size(max = 300, message = "fileKey cannot exceed 300 characters")
        String fileKey,

        @NotBlank(message = "fileName is required")
        @Size(max = 200, message = "fileName cannot exceed 200 characters")
        String fileName,

        @NotBlank(message = "contentType is required")
        @Size(max = 100, message = "contentType cannot exceed 100 characters")
        String contentType,

        @NotNull(message = "sizeBytes is required")
        @Min(value = 0, message = "sizeBytes cannot be negative")
        @Max(value = 52_428_800L, message = "sizeBytes cannot exceed 50 MB")
        Long sizeBytes
) {
}
