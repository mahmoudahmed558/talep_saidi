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
 * Learning Path aggregate root grouping sequenced courses into an organized educational journey (CAT-004, CAT-006).
 * Mapped to {@code learning_paths} in V002 + V009 + V011.
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "learning_paths")
public class LearningPath extends BaseEntity {

    @Column(name = "teacher_id", nullable = false, updatable = false)
    private UUID teacherId;

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Column(name = "description", columnDefinition = "text")
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private CourseStatus status;

    @Column(name = "created_by", nullable = false, updatable = false)
    private UUID createdBy;

    @Column(name = "submitted_by")
    private UUID submittedBy;

    @Column(name = "submitted_at")
    private Instant submittedAt;

    @Column(name = "approved_by")
    private UUID approvedBy;

    @Column(name = "approved_at")
    private Instant approvedAt;

    @Column(name = "published_by")
    private UUID publishedBy;

    @Column(name = "published_at")
    private Instant publishedAt;

    @Column(name = "review_note", columnDefinition = "text")
    private String reviewNote;

    @Column(name = "archived_by")
    private UUID archivedBy;

    @Column(name = "archived_at")
    private Instant archivedAt;

    private LearningPath(UUID teacherId, UUID createdBy, String title, String description) {
        this.teacherId = Objects.requireNonNull(teacherId, "teacherId must not be null");
        this.createdBy = Objects.requireNonNull(createdBy, "createdBy must not be null");
        this.title = validateTitle(title);
        this.description = trimNullable(description);
        this.status = CourseStatus.DRAFT;
    }

    public static LearningPath createDraft(UUID teacherId, UUID createdBy, String title, String description) {
        return new LearningPath(teacherId, createdBy, title, description);
    }

    public void updateDetails(String title, String description) {
        if (this.status != CourseStatus.DRAFT && this.status != CourseStatus.REJECTED) {
            throw new BusinessException(
                    ErrorCode.LEARNING_PATH_STATE_INVALID,
                    "Learning path can only be modified in DRAFT or REJECTED state (current: " + this.status + ")"
            );
        }
        if (title != null) {
            this.title = validateTitle(title);
        }
        if (description != null) {
            this.description = trimNullable(description);
        }
    }

    public ContentTransitionResult submitForReview(UUID actorId, String note, Instant now) {
        ContentTransitionResult result = ContentPublishingStateMachine.transition(
                this.status,
                ContentWorkflowAction.SUBMIT,
                actorId,
                true,
                note,
                now,
                ErrorCode.LEARNING_PATH_STATE_INVALID
        );
        this.status = result.toStatus();
        this.submittedBy = result.actorId();
        this.submittedAt = result.occurredAt();
        if (result.note() != null) {
            this.reviewNote = result.note();
        }
        return result;
    }

    public ContentTransitionResult approve(UUID actorId, boolean actorIsTeacherOwner, String note, Instant now) {
        ContentTransitionResult result = ContentPublishingStateMachine.transition(
                this.status,
                ContentWorkflowAction.APPROVE,
                actorId,
                actorIsTeacherOwner,
                note,
                now,
                ErrorCode.LEARNING_PATH_STATE_INVALID
        );
        this.status = result.toStatus();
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
                ErrorCode.LEARNING_PATH_STATE_INVALID
        );
        this.status = result.toStatus();
        this.reviewNote = result.note();
        return result;
    }

    public ContentTransitionResult publish(UUID actorId, boolean actorIsTeacherOwner, Instant now) {
        ContentTransitionResult result = ContentPublishingStateMachine.transition(
                this.status,
                ContentWorkflowAction.PUBLISH,
                actorId,
                actorIsTeacherOwner,
                null,
                now,
                ErrorCode.LEARNING_PATH_STATE_INVALID
        );
        this.status = result.toStatus();
        this.publishedBy = result.actorId();
        this.publishedAt = result.occurredAt();
        return result;
    }

    public ContentTransitionResult archive(UUID actorId, boolean actorIsTeacherOwner, String note, Instant now) {
        ContentTransitionResult result = ContentPublishingStateMachine.transition(
                this.status,
                ContentWorkflowAction.ARCHIVE,
                actorId,
                actorIsTeacherOwner,
                note,
                now,
                ErrorCode.LEARNING_PATH_STATE_INVALID
        );
        this.status = result.toStatus();
        this.archivedBy = result.actorId();
        this.archivedAt = result.occurredAt();
        return result;
    }

    public ContentTransitionResult archive() {
        return archive(this.teacherId, true, null, Instant.now());
    }

    public ContentTransitionResult restoreToDraft(UUID actorId, boolean actorIsTeacherOwner, String note, Instant now) {
        ContentTransitionResult result = ContentPublishingStateMachine.transition(
                this.status,
                ContentWorkflowAction.RESTORE,
                actorId,
                actorIsTeacherOwner,
                note,
                now,
                ErrorCode.LEARNING_PATH_STATE_INVALID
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
        return result;
    }

    public ContentTransitionResult restoreToDraft() {
        return restoreToDraft(this.teacherId, true, null, Instant.now());
    }

    public boolean isArchived() {
        return this.status == CourseStatus.ARCHIVED;
    }

    public boolean isPublished() {
        return this.status == CourseStatus.PUBLISHED;
    }

    private static String validateTitle(String title) {
        if (title == null || title.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Learning path title must not be blank");
        }
        String trimmed = title.trim();
        if (trimmed.length() < 2 || trimmed.length() > 200) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED,
                    "Learning path title must be between 2 and 200 characters"
            );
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
