package com.elsaidi.TalebSaidi.catalog.api;

import com.elsaidi.TalebSaidi.catalog.domain.LessonDeliveryType;

import java.util.List;
import java.util.UUID;

/**
 * Detailed student/visitor view of a course lesson (CAT-007, BR-01, Wave 04 ISS-11.3).
 */
public record StudentLessonView(
        UUID id,
        UUID courseId,
        UUID sectionId,
        String title,
        String description,
        LessonDeliveryType deliveryType,
        String contentText,
        String thumbnailKey,
        Integer durationSec,
        boolean freePreview,
        int sortOrder,
        UUID videoAssetId,
        boolean hasFullAccess,
        List<StudentAttachmentView> attachments
) {
    public StudentLessonView(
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
        this(id, courseId, sectionId, title, description, LessonDeliveryType.VIDEO, null, null,
                durationSec, freePreview, sortOrder, videoAssetId, hasFullAccess, attachments);
    }
}
