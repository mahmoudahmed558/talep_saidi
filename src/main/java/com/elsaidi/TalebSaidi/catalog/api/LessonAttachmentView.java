package com.elsaidi.TalebSaidi.catalog.api;

import java.time.Instant;
import java.util.UUID;

/**
 * Teacher-space view of a lesson attachment resource (CAT-003).
 */
public record LessonAttachmentView(
        UUID id,
        UUID lessonId,
        String fileKey,
        String fileName,
        String contentType,
        long sizeBytes,
        Instant createdAt
) {
}
