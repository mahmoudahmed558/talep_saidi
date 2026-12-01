package com.elsaidi.TalebSaidi.platform.domain;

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
 * Super Admin broadcast campaign and optional global system banner aggregate (Wave 07 — ISS-01).
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "admin_broadcasts")
public class AdminBroadcast extends BaseEntity {

    public enum AudienceType {
        ALL_USERS,
        ALL_STUDENTS,
        STUDENTS_BY_GRADE,
        ALL_TEACHERS,
        ALL_MODERATORS,
        TEACHER_SPACE_STUDENTS
    }

    public enum BannerSeverity {
        INFO,
        WARNING,
        CRITICAL
    }

    public enum BroadcastStatus {
        SCHEDULED,
        QUEUED,
        PROCESSING,
        COMPLETED,
        PARTIAL_FAILURE,
        CANCELLED,
        EXPIRED
    }

    @Column(name = "idempotency_key", nullable = false, updatable = false, length = 120, unique = true)
    private String idempotencyKey;

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Column(name = "body", nullable = false, columnDefinition = "TEXT")
    private String body;

    @Enumerated(EnumType.STRING)
    @Column(name = "audience_type", nullable = false, length = 30)
    private AudienceType audienceType;

    @Column(name = "target_grade", length = 20)
    private String targetGrade;

    @Column(name = "target_teacher_id")
    private UUID targetTeacherId;

    @Column(name = "show_as_banner", nullable = false)
    private boolean showAsBanner = false;

    @Enumerated(EnumType.STRING)
    @Column(name = "banner_severity", nullable = false, length = 20)
    private BannerSeverity bannerSeverity = BannerSeverity.INFO;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private BroadcastStatus status = BroadcastStatus.QUEUED;

    @Column(name = "scheduled_at")
    private Instant scheduledAt;

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Column(name = "estimated_recipients", nullable = false)
    private int estimatedRecipients = 0;

    @Column(name = "delivered_count", nullable = false)
    private int deliveredCount = 0;

    @Column(name = "failed_count", nullable = false)
    private int failedCount = 0;

    @Column(name = "retry_count", nullable = false)
    private int retryCount = 0;

    @Column(name = "last_error", columnDefinition = "TEXT")
    private String lastError;

    @Column(name = "reason", nullable = false, columnDefinition = "TEXT")
    private String reason;

    @Column(name = "created_by", nullable = false, updatable = false)
    private UUID createdBy;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "cancelled_by")
    private UUID cancelledBy;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    public static AdminBroadcast create(
            String idempotencyKey,
            String title,
            String body,
            AudienceType audienceType,
            String targetGrade,
            UUID targetTeacherId,
            boolean showAsBanner,
            BannerSeverity bannerSeverity,
            Instant scheduledAt,
            Instant expiresAt,
            int estimatedRecipients,
            String reason,
            UUID createdBy,
            Instant now) {
        if (idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.trim().length() > 120) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Valid idempotencyKey (1..120 chars) is required");
        }
        if (title == null || title.isBlank() || title.trim().length() > 200) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Broadcast title must be 1..200 characters");
        }
        if (body == null || body.isBlank() || body.trim().length() > 4000) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Broadcast body must be 1..4000 characters");
        }
        if (reason == null || reason.trim().length() < 5) {
            throw new BusinessException(ErrorCode.ADMIN_REASON_REQUIRED);
        }
        Objects.requireNonNull(audienceType, "audienceType must not be null");
        Objects.requireNonNull(createdBy, "createdBy must not be null");

        if (audienceType == AudienceType.STUDENTS_BY_GRADE && (targetGrade == null || targetGrade.isBlank())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "targetGrade is required for STUDENTS_BY_GRADE audience");
        }
        if (audienceType == AudienceType.TEACHER_SPACE_STUDENTS && targetTeacherId == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "targetTeacherId is required for TEACHER_SPACE_STUDENTS audience");
        }
        if (expiresAt != null && scheduledAt != null && !expiresAt.isAfter(scheduledAt)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "expiresAt must be after scheduledAt");
        }
        if (expiresAt != null && !expiresAt.isAfter(now)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "expiresAt must be in the future");
        }

        AdminBroadcast b = new AdminBroadcast();
        b.idempotencyKey = idempotencyKey.trim();
        b.title = title.trim();
        b.body = body.trim();
        b.audienceType = audienceType;
        b.targetGrade = targetGrade != null && !targetGrade.isBlank() ? targetGrade.trim().toUpperCase() : null;
        b.targetTeacherId = targetTeacherId;
        b.showAsBanner = showAsBanner;
        b.bannerSeverity = bannerSeverity != null ? bannerSeverity : BannerSeverity.INFO;
        b.scheduledAt = scheduledAt;
        b.expiresAt = expiresAt;
        b.estimatedRecipients = Math.max(0, estimatedRecipients);
        b.reason = reason.trim();
        b.createdBy = createdBy;
        b.status = (scheduledAt != null && scheduledAt.isAfter(now))
                ? BroadcastStatus.SCHEDULED
                : BroadcastStatus.QUEUED;
        return b;
    }

    public void markProcessing() {
        if (this.status == BroadcastStatus.CANCELLED || this.status == BroadcastStatus.EXPIRED) {
            return;
        }
        this.status = BroadcastStatus.PROCESSING;
    }

    public void recordDeliveryProgress(int totalDelivered, int totalFailed, String lastError, Instant now) {
        this.deliveredCount = Math.max(0, totalDelivered);
        this.failedCount = Math.max(0, totalFailed);
        this.lastError = lastError;
        if (totalFailed > 0) {
            this.status = BroadcastStatus.PARTIAL_FAILURE;
        } else {
            this.status = BroadcastStatus.COMPLETED;
            this.completedAt = now;
        }
    }

    public void queueForRetry() {
        if (this.status == BroadcastStatus.CANCELLED || this.status == BroadcastStatus.EXPIRED) {
            throw new BusinessException(ErrorCode.BROADCAST_STATE_INVALID, "Cancelled or expired broadcast cannot be retried");
        }
        this.retryCount += 1;
        this.status = BroadcastStatus.QUEUED;
        this.lastError = null;
    }

    public void cancel(UUID actorId, Instant now) {
        if (this.status == BroadcastStatus.CANCELLED) {
            throw new BusinessException(ErrorCode.BROADCAST_STATE_INVALID, "Broadcast is already cancelled");
        }
        this.status = BroadcastStatus.CANCELLED;
        this.showAsBanner = false;
        this.cancelledBy = actorId;
        this.cancelledAt = now;
    }

    public void expire() {
        if (this.status != BroadcastStatus.CANCELLED && this.status != BroadcastStatus.EXPIRED) {
            this.status = BroadcastStatus.EXPIRED;
            this.showAsBanner = false;
        }
    }
}
