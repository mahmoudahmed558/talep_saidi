package com.elsaidi.TalebSaidi.catalog.domain;

import com.elsaidi.TalebSaidi.common.domain.BaseEntity;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Lesson entity inside a {@link CourseSection} and {@link Course} linking instructional metadata,
 * explicit free-preview flag, optional view ceiling (BR-15), decoupled {@code videoAssetId} reference
 * from {@code media}, soft-delete archival, and strict publishing workflow state machine (CAT-003, CAT-006).
 *
 * <p>Mapped to {@code lessons} (V002__catalog.sql + V011__lessons_and_content_workflow.sql).</p>
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "lessons")
public class Lesson extends BaseEntity {

    @Column(name = "course_id", nullable = false, updatable = false)
    private UUID courseId;

    @Column(name = "section_id", nullable = false)
    private UUID sectionId;

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(name = "delivery_type", nullable = false, length = 20)
    private LessonDeliveryType deliveryType = LessonDeliveryType.VIDEO;

    @Column(name = "content_text", columnDefinition = "TEXT")
    private String contentText;

    @Column(name = "thumbnail_key", length = 300)
    private String thumbnailKey;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder = 0;

    @Column(name = "is_free_preview", nullable = false)
    private boolean freePreview = false;

    @Column(name = "max_views")
    private Integer maxViews;

    @Column(name = "video_asset_id")
    private UUID videoAssetId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private CourseStatus status = CourseStatus.DRAFT;

    @Column(name = "created_by", nullable = false, updatable = false)
    private UUID createdBy;

    @Column(name = "submitted_by")
    private UUID submittedBy;

    @Column(name = "submitted_at")
    private Instant submittedAt;

    @Column(name = "reviewed_by")
    private UUID reviewedBy;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Column(name = "approved_by")
    private UUID approvedBy;

    @Column(name = "approved_at")
    private Instant approvedAt;

    @Column(name = "review_note", columnDefinition = "TEXT")
    private String reviewNote;

    @Column(name = "published_by")
    private UUID publishedBy;

    @Column(name = "published_at")
    private Instant publishedAt;

    @Column(name = "archived_by")
    private UUID archivedBy;

    @Column(name = "archived_at")
    private Instant archivedAt;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    private Lesson(
            UUID courseId,
            UUID sectionId,
            UUID createdBy,
            String title,
            String description,
            LessonDeliveryType deliveryType,
            String contentText,
            String thumbnailKey,
            int sortOrder,
            boolean freePreview,
            Integer maxViews,
            UUID videoAssetId) {
        this.courseId = Objects.requireNonNull(courseId, "courseId must not be null");
        this.sectionId = Objects.requireNonNull(sectionId, "sectionId must not be null");
        this.createdBy = Objects.requireNonNull(createdBy, "createdBy must not be null");
        this.title = validateTitle(title);
        this.description = trimNullable(description);
        this.deliveryType = deliveryType != null ? deliveryType : LessonDeliveryType.VIDEO;
        this.contentText = trimNullable(contentText);
        this.thumbnailKey = validateThumbnailKey(thumbnailKey);
        this.sortOrder = validateSortOrder(sortOrder);
        this.freePreview = freePreview;
        this.maxViews = validateMaxViews(maxViews);
        this.videoAssetId = videoAssetId;
        this.status = CourseStatus.DRAFT;
    }

    public static Lesson createDraft(
            UUID courseId,
            UUID sectionId,
            UUID createdBy,
            String title,
            String description,
            int sortOrder,
            boolean freePreview,
            Integer maxViews,
            UUID videoAssetId) {
        return createDraft(courseId, sectionId, createdBy, title, description,
                LessonDeliveryType.VIDEO, null, null, sortOrder, freePreview, maxViews, videoAssetId);
    }

    public static Lesson createDraft(
            UUID courseId,
            UUID sectionId,
            UUID createdBy,
            String title,
            String description,
            LessonDeliveryType deliveryType,
            String contentText,
            String thumbnailKey,
            int sortOrder,
            boolean freePreview,
            Integer maxViews,
            UUID videoAssetId) {
        return new Lesson(
                courseId,
                sectionId,
                createdBy,
                title,
                description,
                deliveryType,
                contentText,
                thumbnailKey,
                sortOrder,
                freePreview,
                maxViews,
                videoAssetId
        );
    }

    /**
     * Updates mutable lesson details only while in {@link CourseStatus#DRAFT} or {@link CourseStatus#REJECTED}.
     */
    public void updateDraftDetails(
            String title,
            String description,
            Boolean freePreview,
            Integer maxViews,
            boolean clearMaxViews,
            UUID videoAssetId,
            boolean clearVideoAsset) {
        updateDraftDetails(title, description, null, null, null, false, freePreview, maxViews, clearMaxViews, videoAssetId, clearVideoAsset);
    }

    public void updateDraftDetails(
            String title,
            String description,
            LessonDeliveryType deliveryType,
            String contentText,
            String thumbnailKey,
            boolean clearThumbnail,
            Boolean freePreview,
            Integer maxViews,
            boolean clearMaxViews,
            UUID videoAssetId,
            boolean clearVideoAsset) {
        requireEditableState();
        if (title != null) {
            this.title = validateTitle(title);
        }
        if (description != null) {
            this.description = trimNullable(description);
        }
        if (deliveryType != null) {
            this.deliveryType = deliveryType;
        }
        if (contentText != null) {
            this.contentText = trimNullable(contentText);
        }
        if (clearThumbnail) {
            this.thumbnailKey = null;
        } else if (thumbnailKey != null) {
            this.thumbnailKey = validateThumbnailKey(thumbnailKey);
        }
        if (freePreview != null) {
            this.freePreview = freePreview;
        }
        if (clearMaxViews) {
            this.maxViews = null;
        } else if (maxViews != null) {
            this.maxViews = validateMaxViews(maxViews);
        }
        if (clearVideoAsset) {
            this.videoAssetId = null;
        } else if (videoAssetId != null) {
            this.videoAssetId = videoAssetId;
        }
    }

    public void updateThumbnailKey(String newThumbnailKey) {
        if (isArchived()) {
            throw new BusinessException(ErrorCode.LESSON_STATE_INVALID, "Cannot update thumbnail of an ARCHIVED lesson");
        }
        this.thumbnailKey = validateThumbnailKey(newThumbnailKey);
    }

    public void updateSortOrder(int newSortOrder) {
        this.sortOrder = validateSortOrder(newSortOrder);
    }

    public ContentTransitionResult submitForReview(UUID actorId, String note, Instant now) {
        ContentTransitionResult result = ContentPublishingStateMachine.transition(
                this.status,
                ContentWorkflowAction.SUBMIT,
                actorId,
                true, // Both TEACHER and authorized MODERATOR (CONTENT_WRITE) may submit
                note,
                now,
                ErrorCode.LESSON_STATE_INVALID
        );
        this.status = result.toStatus();
        this.submittedBy = result.actorId();
        this.submittedAt = result.occurredAt();
        if (result.note() != null) {
            this.reviewNote = result.note();
        }
        return result;
    }

    /**
     * Approves a lesson in {@link CourseStatus#PENDING_REVIEW} (TEACHER owner only, BR-02).
     * Strictly separated from {@link #publish(UUID, boolean, Instant)} per CAT-006.
     */
    public ContentTransitionResult approve(UUID actorId, boolean actorIsTeacherOwner, String note, Instant now) {
        if (this.deliveryType != LessonDeliveryType.READING && this.videoAssetId == null) {
            throw new BusinessException(
                    ErrorCode.LESSON_MEDIA_NOT_READY,
                    "Video/mixed lesson cannot be approved without an attached valid READY video asset"
            );
        }
        ContentTransitionResult result = ContentPublishingStateMachine.transition(
                this.status,
                ContentWorkflowAction.APPROVE,
                actorId,
                actorIsTeacherOwner,
                note,
                now,
                ErrorCode.LESSON_STATE_INVALID
        );
        this.status = result.toStatus();
        this.reviewedBy = result.actorId();
        this.reviewedAt = result.occurredAt();
        this.approvedBy = result.actorId();
        this.approvedAt = result.occurredAt();
        this.reviewNote = result.note();
        return result;
    }

    public ContentTransitionResult reject(UUID actorId, boolean actorIsTeacherOwner, String reviewNote, Instant now) {
        ContentTransitionResult result = ContentPublishingStateMachine.transition(
                this.status,
                ContentWorkflowAction.REJECT,
                actorId,
                actorIsTeacherOwner,
                reviewNote,
                now,
                ErrorCode.LESSON_STATE_INVALID
        );
        this.status = result.toStatus();
        this.reviewedBy = result.actorId();
        this.reviewedAt = result.occurredAt();
        this.reviewNote = result.note();
        return result;
    }

    /**
     * Publishes an {@link CourseStatus#APPROVED} lesson (TEACHER owner only, CAT-003 DoD + CAT-006).
     * Requires a linked video asset (validated as READY by application service).
     */
    public ContentTransitionResult publish(UUID actorId, boolean actorIsTeacherOwner, Instant now) {
        if (this.deliveryType != LessonDeliveryType.READING && this.videoAssetId == null) {
            throw new BusinessException(
                    ErrorCode.LESSON_MEDIA_NOT_READY,
                    "Video/mixed lesson cannot be published without an attached valid READY video asset"
            );
        }
        ContentTransitionResult result = ContentPublishingStateMachine.transition(
                this.status,
                ContentWorkflowAction.PUBLISH,
                actorId,
                actorIsTeacherOwner,
                null,
                now,
                ErrorCode.LESSON_STATE_INVALID
        );
        this.status = result.toStatus();
        this.publishedBy = result.actorId();
        this.publishedAt = result.occurredAt();
        return result;
    }

    /**
     * Logical soft-delete / archival per CAT-003 and BR-13 (TEACHER owner only).
     */
    public ContentTransitionResult softDelete(UUID actorId, boolean actorIsTeacherOwner, String note, Instant now) {
        ContentTransitionResult result = ContentPublishingStateMachine.transition(
                this.status,
                ContentWorkflowAction.ARCHIVE,
                actorId,
                actorIsTeacherOwner,
                note,
                now,
                ErrorCode.LESSON_STATE_INVALID
        );
        this.status = result.toStatus();
        this.archivedBy = result.actorId();
        this.archivedAt = result.occurredAt();
        this.deletedAt = result.occurredAt();
        return result;
    }

    /**
     * Restores an archived/soft-deleted lesson back to {@link CourseStatus#DRAFT}, clearing prior
     * approval/publish markers so it must go through review again (BR-02).
     */
    public ContentTransitionResult restoreToDraft(UUID actorId, boolean actorIsTeacherOwner, String note, Instant now) {
        ContentTransitionResult result = ContentPublishingStateMachine.transition(
                this.status,
                ContentWorkflowAction.RESTORE,
                actorId,
                actorIsTeacherOwner,
                note,
                now,
                ErrorCode.LESSON_STATE_INVALID
        );
        this.status = result.toStatus();
        this.submittedBy = null;
        this.submittedAt = null;
        this.approvedBy = null;
        this.approvedAt = null;
        this.publishedBy = null;
        this.publishedAt = null;
        this.archivedBy = null;
        this.archivedAt = null;
        this.deletedAt = null;
        return result;
    }

    public boolean isEditable() {
        return this.status == CourseStatus.DRAFT || this.status == CourseStatus.REJECTED;
    }

    public boolean isPublished() {
        return this.status == CourseStatus.PUBLISHED && this.deletedAt == null;
    }

    public boolean isArchived() {
        return this.status == CourseStatus.ARCHIVED;
    }

    public void requireEditableState() {
        if (!isEditable()) {
            throw new BusinessException(
                    ErrorCode.LESSON_STATE_INVALID,
                    "Lesson can only be modified in DRAFT or REJECTED state (current: " + this.status + ")"
            );
        }
    }

    private static String validateTitle(String title) {
        if (title == null || title.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Lesson title must not be blank");
        }
        String trimmed = title.trim();
        if (trimmed.length() < 2 || trimmed.length() > 200) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Lesson title must be between 2 and 200 characters");
        }
        return trimmed;
    }

    private static int validateSortOrder(int sortOrder) {
        if (sortOrder < 0) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Lesson sortOrder cannot be negative");
        }
        return sortOrder;
    }

    private static Integer validateMaxViews(Integer maxViews) {
        if (maxViews != null && maxViews <= 0) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Lesson maxViews must be positive or null for unlimited");
        }
        return maxViews;
    }

    private static String validateThumbnailKey(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            return null;
        }
        String trimmed = rawKey.trim();
        if (trimmed.length() > 300) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Lesson thumbnailKey cannot exceed 300 characters");
        }
        if (trimmed.contains("..") || trimmed.contains("\\")) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Lesson thumbnailKey must be a safe storage key");
        }
        return trimmed;
    }

    private static String trimNullable(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
