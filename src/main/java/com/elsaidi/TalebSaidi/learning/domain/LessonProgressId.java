package com.elsaidi.TalebSaidi.learning.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

/**
 * Composite primary key enforcing uniqueness on {@code (student_id, lesson_id)} (V003__enrollment_learning.sql, LRN-001).
 */
@Embeddable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@EqualsAndHashCode
public class LessonProgressId implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Column(name = "student_id", nullable = false, updatable = false)
    private UUID studentId;

    @Column(name = "lesson_id", nullable = false, updatable = false)
    private UUID lessonId;

    public static LessonProgressId of(UUID studentId, UUID lessonId) {
        return new LessonProgressId(
                Objects.requireNonNull(studentId, "studentId must not be null"),
                Objects.requireNonNull(lessonId, "lessonId must not be null")
        );
    }
}
