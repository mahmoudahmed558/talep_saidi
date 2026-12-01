package com.elsaidi.TalebSaidi.catalog.api;

import com.elsaidi.TalebSaidi.catalog.domain.CourseStatus;
import com.elsaidi.TalebSaidi.catalog.domain.LessonDeliveryType;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Teacher-space view of a {@code Lesson} including media reference, delivery mode, thumbnail,
 * workflow actors/timestamps, free-preview flag, and study attachments (CAT-003, CAT-006, Wave 04).
 */
public record LessonView(
        UUID id,
        UUID courseId,
        UUID sectionId,
        String title,
        String description,
        LessonDeliveryType deliveryType,
        String contentText,
        String thumbnailKey,
        int sortOrder,
        boolean freePreview,
        Integer maxViews,
        UUID videoAssetId,
        String videoStatus,
        Integer videoDurationSec,
        CourseStatus status,
        UUID createdBy,
        UUID submittedBy,
        Instant submittedAt,
        UUID reviewedBy,
        Instant reviewedAt,
        UUID approvedBy,
        Instant approvedAt,
        String reviewNote,
        UUID publishedBy,
        Instant publishedAt,
        UUID archivedBy,
        Instant archivedAt,
        Instant deletedAt,
        List<LessonAttachmentView> attachments,
        Instant createdAt,
        Instant updatedAt,
        long version
) {
    public LessonView(
            UUID id,
            UUID courseId,
            UUID sectionId,
            String title,
            String description,
            int sortOrder,
            boolean freePreview,
            Integer maxViews,
            UUID videoAssetId,
            String videoStatus,
            Integer videoDurationSec,
            CourseStatus status,
            UUID createdBy,
            UUID submittedBy,
            Instant submittedAt,
            UUID reviewedBy,
            Instant reviewedAt,
            UUID approvedBy,
            Instant approvedAt,
            String reviewNote,
            UUID publishedBy,
            Instant publishedAt,
            UUID archivedBy,
            Instant archivedAt,
            Instant deletedAt,
            List<LessonAttachmentView> attachments,
            Instant createdAt,
            Instant updatedAt,
            long version
    ) {
        this(id, courseId, sectionId, title, description, LessonDeliveryType.VIDEO, null, null,
                sortOrder, freePreview, maxViews, videoAssetId, videoStatus, videoDurationSec, status,
                createdBy, submittedBy, submittedAt, reviewedBy, reviewedAt, approvedBy, approvedAt,
                reviewNote, publishedBy, publishedAt, archivedBy, archivedAt, deletedAt,
                attachments, createdAt, updatedAt, version);
    }
}
