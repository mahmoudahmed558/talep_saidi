package com.elsaidi.TalebSaidi.catalog.api;

import java.util.UUID;

/**
 * Student-facing view of a lesson attachment resource (CAT-007, MED-008).
 */
public record StudentAttachmentView(
        UUID id,
        UUID lessonId,
        String fileName,
        String contentType,
        long sizeBytes,
        String downloadUrl
) {
}
