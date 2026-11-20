package com.elsaidi.TalebSaidi.catalog.domain;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.UuidGenerator;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Ordered instructional unit/module inside a {@link Course} (CAT-002).
 * Mapped to {@code course_sections} (V002__catalog.sql + V008__course_sections_visibility_and_order.sql).
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "course_sections")
public class CourseSection {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @Column(name = "course_id", nullable = false)
    private UUID courseId;

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder = 0;

    @Column(name = "hidden", nullable = false)
    private boolean hidden = false;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    private CourseSection(UUID courseId, String title, int sortOrder) {
        this.courseId = Objects.requireNonNull(courseId, "courseId must not be null");
        this.title = validateTitle(title);
        this.sortOrder = validateSortOrder(sortOrder);
        this.hidden = false;
        this.createdAt = Instant.now();
    }

    public static CourseSection create(UUID courseId, String title, int sortOrder) {
        return new CourseSection(courseId, title, sortOrder);
    }

    public void rename(String title) {
        this.title = validateTitle(title);
    }

    public void updateSortOrder(int sortOrder) {
        this.sortOrder = validateSortOrder(sortOrder);
    }

    public void hide() {
        this.hidden = true;
    }

    public void unhide() {
        this.hidden = false;
    }

    public void moveToCourse(UUID targetCourseId, int newSortOrder) {
        this.courseId = Objects.requireNonNull(targetCourseId, "targetCourseId must not be null");
        this.sortOrder = validateSortOrder(newSortOrder);
    }

    private static String validateTitle(String title) {
        if (title == null || title.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Section title must not be blank");
        }
        String trimmed = title.trim();
        if (trimmed.length() > 200) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Section title cannot exceed 200 characters");
        }
        return trimmed;
    }

    private static int validateSortOrder(int sortOrder) {
        if (sortOrder < 0) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Section sortOrder cannot be negative");
        }
        return sortOrder;
    }
}
