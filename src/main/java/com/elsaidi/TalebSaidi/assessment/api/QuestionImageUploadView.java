package com.elsaidi.TalebSaidi.assessment.api;

/**
 * Response returned when uploading a tenant-scoped restricted question image (Wave 04 — ISS-08 / ISS-11.7).
 */
public record QuestionImageUploadView(
        String imageKey,
        String imageUrl,
        String contentType,
        int width,
        int height,
        long sizeBytes
) {
}
