package com.elsaidi.TalebSaidi.media.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * Client request to initiate a direct browser-to-provider video upload ticket (MED-003).
 */
public record CreateVideoUploadRequest(
        @NotBlank(message = "Video title must not be blank")
        @Size(min = 2, max = 200, message = "Video title must be between 2 and 200 characters")
        String title,

        @Positive(message = "Expected video size in bytes must be positive when specified")
        Long expectedSizeBytes
) {
    public CreateVideoUploadRequest(String title) {
        this(title, null);
    }
}
