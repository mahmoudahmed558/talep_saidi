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

import java.util.Objects;
import java.util.UUID;

/**
 * Learning Path aggregate root grouping sequenced courses into an organized educational journey (CAT-004).
 * Mapped to {@code learning_paths} in V002 + V009.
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
        if (this.status == CourseStatus.ARCHIVED) {
            throw new BusinessException(
                    ErrorCode.LEARNING_PATH_STATE_INVALID,
                    "Archived learning paths cannot be modified directly"
            );
        }
        if (title != null) {
            this.title = validateTitle(title);
        }
        if (description != null) {
            this.description = trimNullable(description);
        }
    }

    public void publish() {
        if (this.status == CourseStatus.ARCHIVED) {
            throw new BusinessException(
                    ErrorCode.LEARNING_PATH_STATE_INVALID,
                    "Archived learning paths cannot be published directly; restore to draft first"
            );
        }
        this.status = CourseStatus.PUBLISHED;
    }

    public void archive() {
        if (this.status == CourseStatus.ARCHIVED) {
            return;
        }
        this.status = CourseStatus.ARCHIVED;
    }

    public void restoreToDraft() {
        if (this.status != CourseStatus.ARCHIVED) {
            throw new BusinessException(
                    ErrorCode.LEARNING_PATH_STATE_INVALID,
                    "Only ARCHIVED learning paths can be restored to DRAFT"
            );
        }
        this.status = CourseStatus.DRAFT;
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
