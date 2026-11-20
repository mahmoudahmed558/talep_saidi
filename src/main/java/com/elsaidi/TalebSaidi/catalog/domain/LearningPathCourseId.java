package com.elsaidi.TalebSaidi.catalog.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.AccessLevel;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

/**
 * Composite primary key for {@code learning_path_courses (path_id, course_id)} (CAT-004, V002).
 */
@Getter
@EqualsAndHashCode
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Embeddable
public class LearningPathCourseId implements Serializable {

    @Column(name = "path_id", nullable = false, updatable = false)
    private UUID pathId;

    @Column(name = "course_id", nullable = false, updatable = false)
    private UUID courseId;

    public LearningPathCourseId(UUID pathId, UUID courseId) {
        this.pathId = Objects.requireNonNull(pathId, "pathId must not be null");
        this.courseId = Objects.requireNonNull(courseId, "courseId must not be null");
    }
}
