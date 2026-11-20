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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Course aggregate root serving as the primary unit of enrollment and publishing within
 * a teacher's isolated tenant space (CAT-001, PRD-005, BR-02, BR-13).
 * Mapped to {@code courses} in V002__catalog.sql.
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "courses")
public class Course extends BaseEntity {

    public static final String DEFAULT_CURRENCY = "EGP";
    private static final Pattern SLUG_PATTERN = Pattern.compile("^[a-z0-9]+(?:-[a-z0-9]+)*$");
    private static final Pattern CURRENCY_PATTERN = Pattern.compile("^[A-Z]{3}$");

    @Column(name = "teacher_id", nullable = false, updatable = false)
    private UUID teacherId;

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Column(name = "slug", nullable = false, length = 120)
    private String slug;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(name = "grade_level", nullable = false, length = 20)
    private CourseGradeLevel gradeLevel;

    @Column(name = "cover_key", length = 300)
    private String coverKey;

    @Column(name = "price_minor", nullable = false)
    private int priceMinor = 0;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "currency", nullable = false, length = 3, columnDefinition = "char(3)")
    private String currency = DEFAULT_CURRENCY;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private CourseStatus status = CourseStatus.DRAFT;

    @Column(name = "created_by", nullable = false, updatable = false)
    private UUID createdBy;

    @Column(name = "approved_by")
    private UUID approvedBy;

    @Column(name = "review_note", columnDefinition = "TEXT")
    private String reviewNote;

    @Column(name = "published_at")
    private Instant publishedAt;

    private Course(
            UUID teacherId,
            UUID createdBy,
            String title,
            String slug,
            String description,
            CourseGradeLevel gradeLevel,
            String coverKey,
            int priceMinor,
            String currency) {
        this.teacherId = Objects.requireNonNull(teacherId, "teacherId must not be null");
        this.createdBy = Objects.requireNonNull(createdBy, "createdBy must not be null");
        this.title = validateTitle(title);
        this.slug = normalizeAndValidateSlug(slug);
        this.description = trimNullable(description);
        this.gradeLevel = Objects.requireNonNull(gradeLevel, "gradeLevel must not be null");
        this.coverKey = validateCoverKey(coverKey);
        this.priceMinor = validatePriceMinor(priceMinor);
        this.currency = normalizeAndValidateCurrency(currency);
        this.status = CourseStatus.DRAFT;
    }

    public static Course createDraft(
            UUID teacherId,
            UUID createdBy,
            String title,
            String slug,
            String description,
            CourseGradeLevel gradeLevel,
            String coverKey,
            Integer priceMinor,
            String currency) {
        int effectivePrice = priceMinor != null ? priceMinor : 0;
        String effectiveCurrency = (currency != null && !currency.isBlank()) ? currency : DEFAULT_CURRENCY;
        return new Course(
                teacherId,
                createdBy,
                title,
                slug,
                description,
                gradeLevel,
                coverKey,
                effectivePrice,
                effectiveCurrency
        );
    }

    /**
     * Updates mutable course details while in {@link CourseStatus#DRAFT} or {@link CourseStatus#REJECTED}.
     * Published and archived courses cannot be edited directly in place (BR-02).
     */
    public void updateDraftDetails(
            String title,
            String slug,
            String description,
            CourseGradeLevel gradeLevel,
            String coverKey,
            Integer priceMinor,
            String currency) {
        if (this.status != CourseStatus.DRAFT && this.status != CourseStatus.REJECTED) {
            throw new BusinessException(
                    ErrorCode.COURSE_STATE_INVALID,
                    "Course can only be modified in DRAFT or REJECTED state (current: " + this.status + ")"
            );
        }
        if (title != null) {
            this.title = validateTitle(title);
        }
        if (slug != null) {
            this.slug = normalizeAndValidateSlug(slug);
        }
        if (description != null) {
            this.description = trimNullable(description);
        }
        if (gradeLevel != null) {
            this.gradeLevel = gradeLevel;
        }
        if (coverKey != null) {
            this.coverKey = validateCoverKey(coverKey);
        }
        if (priceMinor != null) {
            this.priceMinor = validatePriceMinor(priceMinor);
        }
        if (currency != null) {
            this.currency = normalizeAndValidateCurrency(currency);
        }
    }

    /**
     * Soft-hides/archives a course per BR-13 (logical archival instead of destructive delete).
     */
    public void archive() {
        if (this.status == CourseStatus.ARCHIVED) {
            return;
        }
        this.status = CourseStatus.ARCHIVED;
    }

    /**
     * Restores an archived course back into {@link CourseStatus#DRAFT}, clearing approval/publish
     * timestamps so it must pass teacher approval again before becoming visible (BR-02).
     */
    public void restoreToDraft() {
        if (this.status != CourseStatus.ARCHIVED) {
            throw new BusinessException(
                    ErrorCode.COURSE_STATE_INVALID,
                    "Only ARCHIVED courses can be restored to DRAFT"
            );
        }
        this.status = CourseStatus.DRAFT;
        this.approvedBy = null;
        this.publishedAt = null;
    }

    /**
     * Transitions course to {@link CourseStatus#PUBLISHED} state with mandatory approver and publication timestamp (BR-02).
     */
    public void publish(UUID approvedBy, Instant publishedAt) {
        if (this.status == CourseStatus.ARCHIVED) {
            throw new BusinessException(
                    ErrorCode.COURSE_STATE_INVALID,
                    "Archived courses cannot be published directly; restore to draft first"
            );
        }
        this.approvedBy = Objects.requireNonNull(approvedBy, "approvedBy must not be null to publish course (BR-02)");
        this.publishedAt = Objects.requireNonNull(publishedAt, "publishedAt must not be null to publish course (BR-02)");
        this.status = CourseStatus.PUBLISHED;
    }

    public boolean isArchived() {
        return this.status == CourseStatus.ARCHIVED;
    }

    public boolean isPublished() {
        return this.status == CourseStatus.PUBLISHED;
    }

    public static String normalizeAndValidateSlug(String rawSlug) {
        if (rawSlug == null || rawSlug.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Course slug must not be blank");
        }
        String normalized = rawSlug.trim().toLowerCase();
        if (normalized.length() < 2 || normalized.length() > 120) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Course slug must be between 2 and 120 characters");
        }
        if (!SLUG_PATTERN.matcher(normalized).matches()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Course slug must contain only lowercase alphanumeric characters and single hyphens");
        }
        return normalized;
    }

    private static String validateTitle(String title) {
        if (title == null || title.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Course title must not be blank");
        }
        String trimmed = title.trim();
        if (trimmed.length() > 200) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Course title cannot exceed 200 characters");
        }
        return trimmed;
    }

    private static String validateCoverKey(String coverKey) {
        if (coverKey == null || coverKey.isBlank()) {
            return null;
        }
        String trimmed = coverKey.trim();
        if (trimmed.length() > 300) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Course coverKey cannot exceed 300 characters");
        }
        return trimmed;
    }

    private static int validatePriceMinor(int priceMinor) {
        if (priceMinor < 0) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "priceMinor cannot be negative");
        }
        return priceMinor;
    }

    private static String normalizeAndValidateCurrency(String currency) {
        if (currency == null || currency.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Currency must not be blank");
        }
        String normalized = currency.trim().toUpperCase();
        if (!CURRENCY_PATTERN.matcher(normalized).matches()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Currency must be a 3-letter ISO-4217 code (e.g. EGP)");
        }
        return normalized;
    }

    private static String trimNullable(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
