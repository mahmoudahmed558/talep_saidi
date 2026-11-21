package com.elsaidi.TalebSaidi.catalog.api;

import java.util.List;
import java.util.UUID;

/**
 * Detailed student/visitor view of a course lesson (CAT-007, BR-01).
 * Returned only if free preview or active enrollment access is granted.
 */
public record StudentLessonView(
        UUID id,
        UUID courseId,
        UUID sectionId,
        String title,
        String description,
        Integer durationSec,
        boolean freePreview,
        int sortOrder,
        UUID videoAssetId,
        boolean hasFullAccess,
        List<StudentAttachmentView> attachments
) {
}
