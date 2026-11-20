package com.elsaidi.TalebSaidi.teacherspace.domain;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Tenant root aggregate representing an isolated teacher space (TEN-001).
 * Mapped to {@code teacher_profiles} in V001__identity.sql.
 * Has RESTRICT delete behavior (BR-13) to prevent accidental loss of tenant space.
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "teacher_profiles")
public class TeacherProfile {

    public static final int DEFAULT_MAX_STUDENTS = 20000;
    public static final int DEFAULT_MAX_STAFF = 10;
    public static final int DEFAULT_MAX_VIDEO_ASSETS = 500;
    public static final int DEFAULT_MAX_VIDEO_MINUTES = 6000;
    private static final Pattern SLUG_PATTERN = Pattern.compile("^[a-z0-9]+(?:-[a-z0-9]+)*$");

    @Id
    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "display_name", nullable = false, length = 120)
    private String displayName;

    @Column(name = "slug", nullable = false, length = 80, unique = true)
    private String slug;

    @Column(name = "subject", nullable = false, length = 60)
    private String subject;

    @Column(name = "bio", columnDefinition = "TEXT")
    private String bio;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private TeacherStatus status = TeacherStatus.ACTIVE;

    @Column(name = "max_students", nullable = false)
    private int maxStudents = DEFAULT_MAX_STUDENTS;

    @Column(name = "max_staff", nullable = false)
    private int maxStaff = DEFAULT_MAX_STAFF;

    @Column(name = "max_video_assets", nullable = false)
    private int maxVideoAssets = DEFAULT_MAX_VIDEO_ASSETS;

    @Column(name = "max_video_minutes", nullable = false)
    private int maxVideoMinutes = DEFAULT_MAX_VIDEO_MINUTES;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    private TeacherProfile(
            UUID userId,
            String displayName,
            String slug,
            String subject,
            String bio,
            int maxStudents,
            int maxStaff,
            int maxVideoAssets,
            int maxVideoMinutes) {
        this.userId = Objects.requireNonNull(userId, "userId must not be null");
        this.displayName = validateDisplayName(displayName);
        this.slug = normalizeAndValidateSlug(slug);
        this.subject = validateSubject(subject);
        this.bio = bio != null ? bio.trim() : null;
        this.status = TeacherStatus.ACTIVE;
        this.maxStudents = validateMaxStudents(maxStudents);
        this.maxStaff = validateNonNegativeQuota(maxStaff, "maxStaff");
        this.maxVideoAssets = validateNonNegativeQuota(maxVideoAssets, "maxVideoAssets");
        this.maxVideoMinutes = validateNonNegativeQuota(maxVideoMinutes, "maxVideoMinutes");
        this.createdAt = Instant.now();
    }

    public static TeacherProfile create(
            UUID userId,
            String displayName,
            String slug,
            String subject,
            String bio,
            Integer maxStudents,
            Integer maxStaff) {
        return create(userId, displayName, slug, subject, bio, maxStudents, maxStaff, null, null);
    }

    public static TeacherProfile create(
            UUID userId,
            String displayName,
            String slug,
            String subject,
            String bio,
            Integer maxStudents,
            Integer maxStaff,
            Integer maxVideoAssets,
            Integer maxVideoMinutes) {
        int effectiveMaxStudents = (maxStudents != null) ? maxStudents : DEFAULT_MAX_STUDENTS;
        int effectiveMaxStaff = (maxStaff != null) ? maxStaff : DEFAULT_MAX_STAFF;
        int effectiveMaxVideoAssets = (maxVideoAssets != null) ? maxVideoAssets : DEFAULT_MAX_VIDEO_ASSETS;
        int effectiveMaxVideoMinutes = (maxVideoMinutes != null) ? maxVideoMinutes : DEFAULT_MAX_VIDEO_MINUTES;
        return new TeacherProfile(
                userId,
                displayName,
                slug,
                subject,
                bio,
                effectiveMaxStudents,
                effectiveMaxStaff,
                effectiveMaxVideoAssets,
                effectiveMaxVideoMinutes
        );
    }

    public void activate() {
        this.status = TeacherStatus.ACTIVE;
    }

    public void suspend() {
        this.status = TeacherStatus.SUSPENDED;
    }

    public boolean isActive() {
        return this.status == TeacherStatus.ACTIVE;
    }

    public void updateProfile(String displayName, String subject, String bio) {
        if (displayName != null) {
            this.displayName = validateDisplayName(displayName);
        }
        if (subject != null) {
            this.subject = validateSubject(subject);
        }
        if (bio != null) {
            this.bio = bio.trim();
        }
    }

    public void updateLimits(int maxStudents, int maxStaff) {
        this.maxStudents = validateMaxStudents(maxStudents);
        this.maxStaff = validateNonNegativeQuota(maxStaff, "maxStaff");
    }

    public void updateLimits(int maxStudents, int maxStaff, Integer maxVideoAssets, Integer maxVideoMinutes) {
        updateLimits(maxStudents, maxStaff);
        if (maxVideoAssets != null) {
            this.maxVideoAssets = validateNonNegativeQuota(maxVideoAssets, "maxVideoAssets");
        }
        if (maxVideoMinutes != null) {
            this.maxVideoMinutes = validateNonNegativeQuota(maxVideoMinutes, "maxVideoMinutes");
        }
    }

    public static String normalizeAndValidateSlug(String rawSlug) {
        if (rawSlug == null || rawSlug.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Slug must not be blank");
        }
        String normalized = rawSlug.trim().toLowerCase();
        if (normalized.length() < 2 || normalized.length() > 80) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Slug length must be between 2 and 80 characters");
        }
        if (!SLUG_PATTERN.matcher(normalized).matches()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Slug must contain only lowercase alphanumeric characters and single hyphens (e.g. 'mr-ahmed-physics')");
        }
        return normalized;
    }

    private static String validateDisplayName(String name) {
        if (name == null || name.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "DisplayName must not be blank");
        }
        String trimmed = name.trim();
        if (trimmed.length() > 120) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "DisplayName cannot exceed 120 characters");
        }
        return trimmed;
    }

    private static String validateSubject(String sub) {
        if (sub == null || sub.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Subject must not be blank");
        }
        String trimmed = sub.trim();
        if (trimmed.length() > 60) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Subject cannot exceed 60 characters");
        }
        return trimmed;
    }

    private static int validateMaxStudents(int limit) {
        if (limit <= 0) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "maxStudents must be greater than zero");
        }
        return limit;
    }

    private static int validateNonNegativeQuota(int limit, String fieldName) {
        if (limit < 0) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, fieldName + " cannot be negative");
        }
        return limit;
    }
}
