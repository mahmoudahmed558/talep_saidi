package com.elsaidi.TalebSaidi.enrollment.domain;

import com.elsaidi.TalebSaidi.common.domain.BaseEntity;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Course enrollment aggregate root representing a student's subscription to a course (ENR-001).
 *
 * <p>Enforces unique (student_id, course_id) binding, date window checking, and state transitions
 * (ACTIVE, SUSPENDED, EXPIRED). Access to protected educational resources requires an active
 * non-expired non-suspended enrollment (BR-01, BR-13).</p>
 *
 * <p>Mapped to {@code enrollments} (V003__enrollment_learning.sql + V012__enrollment_lifecycle_and_indexes.sql).</p>
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(
        name = "enrollments",
        uniqueConstraints = {
                @UniqueConstraint(name = "ux_enrollment", columnNames = {"student_id", "course_id"})
        }
)
public class Enrollment extends BaseEntity {

    @Column(name = "student_id", nullable = false, updatable = false)
    private UUID studentId;

    @Column(name = "course_id", nullable = false, updatable = false)
    private UUID courseId;

    @Enumerated(EnumType.STRING)
    @Column(name = "source", nullable = false, length = 20)
    private EnrollmentSource source;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private EnrollmentStatus status = EnrollmentStatus.ACTIVE;

    @Column(name = "starts_at", nullable = false)
    private Instant startsAt;

    @Column(name = "expires_at")
    private Instant expiresAt;

    private Enrollment(
            UUID studentId,
            UUID courseId,
            EnrollmentSource source,
            EnrollmentStatus status,
            Instant startsAt,
            Instant expiresAt) {
        this.studentId = Objects.requireNonNull(studentId, "studentId must not be null");
        this.courseId = Objects.requireNonNull(courseId, "courseId must not be null");
        this.source = Objects.requireNonNull(source, "source must not be null");
        this.status = status != null ? status : EnrollmentStatus.ACTIVE;
        this.startsAt = startsAt != null ? startsAt : Instant.now();
        this.expiresAt = expiresAt;

        if (this.expiresAt != null && this.expiresAt.isBefore(this.startsAt)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "expiresAt cannot be earlier than startsAt");
        }
    }

    /**
     * Creates a new active course enrollment.
     */
    public static Enrollment create(
            UUID studentId,
            UUID courseId,
            EnrollmentSource source,
            Instant startsAt,
            Instant expiresAt) {
        return new Enrollment(studentId, courseId, source, EnrollmentStatus.ACTIVE, startsAt, expiresAt);
    }

    /**
     * Creates a new active enrollment starting immediately with no expiration.
     */
    public static Enrollment createOpenEnded(UUID studentId, UUID courseId, EnrollmentSource source) {
        return new Enrollment(studentId, courseId, source, EnrollmentStatus.ACTIVE, Instant.now(), null);
    }

    /**
     * Checks if this enrollment is currently active and within its valid date window.
     */
    public boolean isActive(Instant now) {
        Objects.requireNonNull(now, "now must not be null");
        if (this.status != EnrollmentStatus.ACTIVE) {
            return false;
        }
        if (now.isBefore(this.startsAt)) {
            return false;
        }
        return this.expiresAt == null || !now.isAfter(this.expiresAt);
    }

    /**
     * Checks if this enrollment is expired (either explicitly marked EXPIRED or beyond expiresAt).
     */
    public boolean isExpired(Instant now) {
        Objects.requireNonNull(now, "now must not be null");
        if (this.status == EnrollmentStatus.EXPIRED) {
            return true;
        }
        return this.expiresAt != null && now.isAfter(this.expiresAt);
    }

    /**
     * Checks if this enrollment is revoked or suspended.
     */
    public boolean isSuspended() {
        return this.status == EnrollmentStatus.SUSPENDED;
    }

    /**
     * Checks if the start time has arrived.
     */
    public boolean hasStarted(Instant now) {
        Objects.requireNonNull(now, "now must not be null");
        return !now.isBefore(this.startsAt);
    }

    /**
     * Suspends (revokes) the student's enrollment (BR-13).
     */
    public void suspend() {
        this.status = EnrollmentStatus.SUSPENDED;
    }

    /**
     * Reactivates a suspended enrollment.
     */
    public void reactivate() {
        this.status = EnrollmentStatus.ACTIVE;
    }

    /**
     * Explicitly marks the enrollment as expired.
     */
    public void expire() {
        this.status = EnrollmentStatus.EXPIRED;
    }

    /**
     * Extends or updates the expiration time.
     */
    public void updateExpiration(Instant newExpiresAt) {
        if (newExpiresAt != null && newExpiresAt.isBefore(this.startsAt)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "New expiresAt cannot be earlier than startsAt");
        }
        this.expiresAt = newExpiresAt;
        if (this.status == EnrollmentStatus.EXPIRED && (newExpiresAt == null || !Instant.now().isAfter(newExpiresAt))) {
            this.status = EnrollmentStatus.ACTIVE;
        }
    }

    /**
     * Renews an expired enrollment using a newly redeemed activation code (ENR-003).
     */
    public void renewFromCode(Instant newStartsAt, Instant newExpiresAt) {
        Objects.requireNonNull(newStartsAt, "newStartsAt must not be null");
        if (newExpiresAt != null && newExpiresAt.isBefore(newStartsAt)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "expiresAt cannot be earlier than startsAt");
        }
        this.source = EnrollmentSource.CODE;
        this.status = EnrollmentStatus.ACTIVE;
        this.startsAt = newStartsAt;
        this.expiresAt = newExpiresAt;
    }
}
