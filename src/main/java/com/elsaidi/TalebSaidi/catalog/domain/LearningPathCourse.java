package com.elsaidi.TalebSaidi.catalog.domain;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.Objects;
import java.util.UUID;

/**
 * Ordered course assignment within a {@link LearningPath} (CAT-004).
 * Mapped to {@code learning_path_courses} in V002 + V009.
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "learning_path_courses")
public class LearningPathCourse {

    @EmbeddedId
    private LearningPathCourseId id;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    private LearningPathCourse(LearningPathCourseId id, int sortOrder) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.sortOrder = validateSortOrder(sortOrder);
    }

    public static LearningPathCourse create(UUID pathId, UUID courseId, int sortOrder) {
        return new LearningPathCourse(new LearningPathCourseId(pathId, courseId), sortOrder);
    }

    public void updateSortOrder(int newSortOrder) {
        this.sortOrder = validateSortOrder(newSortOrder);
    }

    public UUID getPathId() {
        return id.getPathId();
    }

    public UUID getCourseId() {
        return id.getCourseId();
    }

    private static int validateSortOrder(int sortOrder) {
        if (sortOrder < 0) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED,
                    "Course sort order in learning path must be non-negative"
            );
        }
        return sortOrder;
    }
}
