package com.elsaidi.TalebSaidi.media.domain;

import com.elsaidi.TalebSaidi.media.application.VideoProcessingStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Encapsulates a video asset uploaded to an external provider (Bunny Stream, Mock, etc.)
 * owned by a specific teacher space (MED-003, MED-004, D-005, ADR-006).
 *
 * <p><strong>Key Invariant:</strong> The internal platform asset identity ({@link #id})
 * is completely decoupled from the provider's external video reference ({@link #providerVideoId}).
 * Video files are never stored or proxied through the Spring Boot application server.</p>
 */
@Entity
@Table(name = "video_assets")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class VideoAsset implements org.springframework.data.domain.Persistable<UUID> {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @jakarta.persistence.Transient
    @lombok.Builder.Default
    private boolean isNew = true;

    @Override
    public boolean isNew() {
        return this.isNew;
    }

    @jakarta.persistence.PostPersist
    @jakarta.persistence.PostLoad
    void markNotNew() {
        this.isNew = false;
    }

    @Column(name = "teacher_id", nullable = false, updatable = false)
    private UUID teacherId;

    @Column(name = "provider", nullable = false, updatable = false, length = 30)
    private String provider;

    @Column(name = "provider_video_id", nullable = false, length = 100)
    private String providerVideoId;

    @Column(name = "title", length = 200)
    private String title;

    @Column(name = "duration_sec")
    private Integer durationSec;

    @Column(name = "codec", length = 40)
    private String codec;

    @Column(name = "size_bytes")
    private Long sizeBytes;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private VideoProcessingStatus status;

    @Column(name = "failure_reason", columnDefinition = "TEXT")
    private String failureReason;

    @Column(name = "uploaded_by", nullable = false, updatable = false)
    private UUID uploadedBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public static VideoAsset createPendingUpload(
            UUID id,
            UUID teacherId,
            String provider,
            String providerVideoId,
            String title,
            UUID uploadedBy
    ) {
        UUID effectiveId = (id != null) ? id : UUID.randomUUID();
        Objects.requireNonNull(teacherId, "teacherId must not be null");
        Objects.requireNonNull(provider, "provider must not be null");
        Objects.requireNonNull(providerVideoId, "providerVideoId must not be null");
        Objects.requireNonNull(uploadedBy, "uploadedBy must not be null");

        Instant now = Instant.now();
        return VideoAsset.builder()
                .id(effectiveId)
                .teacherId(teacherId)
                .provider(provider.trim().toLowerCase())
                .providerVideoId(providerVideoId.trim())
                .title(title != null ? title.trim() : null)
                .durationSec(null)
                .status(VideoProcessingStatus.UPLOADING)
                .failureReason(null)
                .uploadedBy(uploadedBy)
                .createdAt(now)
                .updatedAt(now)
                .build();
    }

    /**
     * Idempotently transitions the asset to {@link VideoProcessingStatus#READY}.
     * If already ready, preserves state and updates duration if newly supplied.
     */
    public void markReady(int durationSeconds) {
        markReady(durationSeconds, this.codec, this.sizeBytes);
    }

    public void markReady(int durationSeconds, String codec, Long sizeBytes) {
        this.status = VideoProcessingStatus.READY;
        if (durationSeconds >= 0) {
            this.durationSec = durationSeconds;
        }
        if (codec != null && !codec.isBlank()) {
            this.codec = codec.trim();
        }
        if (sizeBytes != null && sizeBytes >= 0) {
            this.sizeBytes = sizeBytes;
        }
        this.failureReason = null;
        this.updatedAt = Instant.now();
    }

    /**
     * Marks an in-flight upload as {@link VideoProcessingStatus#CANCELED}.
     * Will never overwrite a {@link VideoProcessingStatus#READY} asset.
     */
    public void markCanceled(String reason) {
        if (this.status == VideoProcessingStatus.READY) {
            return;
        }
        this.status = VideoProcessingStatus.CANCELED;
        this.failureReason = reason;
        this.updatedAt = Instant.now();
    }

    /**
     * Resets a {@code FAILED}, {@code CANCELED}, or stalled {@code UPLOADING} asset for upload retry
     * without creating a duplicate {@code video_assets} row.
     */
    public void resetForRetry(String newProviderVideoId) {
        if (this.status == VideoProcessingStatus.READY || this.status == VideoProcessingStatus.ARCHIVED) {
            return;
        }
        if (newProviderVideoId != null && !newProviderVideoId.isBlank()) {
            this.providerVideoId = newProviderVideoId.trim();
        }
        this.status = VideoProcessingStatus.UPLOADING;
        this.failureReason = null;
        this.updatedAt = Instant.now();
    }

    /**
     * Idempotently transitions the asset to {@link VideoProcessingStatus#FAILED}.
     * Out-of-order protection: will NOT demote an already {@link VideoProcessingStatus#READY} asset.
     */
    public void markFailed(String reason) {
        if (this.status == VideoProcessingStatus.READY) {
            // Out-of-order event safeguard: ready asset cannot be overwritten as failed by a delayed webhook
            return;
        }
        this.status = VideoProcessingStatus.FAILED;
        this.failureReason = reason;
        this.updatedAt = Instant.now();
    }

    /**
     * Updates status to {@link VideoProcessingStatus#PROCESSING} if currently {@link VideoProcessingStatus#UPLOADING}.
     * Out-of-order protection: will NOT overwrite terminal states (READY or FAILED).
     */
    public void markProcessing() {
        if (this.status == VideoProcessingStatus.UPLOADING) {
            this.status = VideoProcessingStatus.PROCESSING;
            this.updatedAt = Instant.now();
        }
    }

    public boolean isReady() {
        return this.status == VideoProcessingStatus.READY;
    }
}
