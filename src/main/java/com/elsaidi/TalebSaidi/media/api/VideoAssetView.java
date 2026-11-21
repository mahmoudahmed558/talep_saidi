package com.elsaidi.TalebSaidi.media.api;

import com.elsaidi.TalebSaidi.media.application.VideoProcessingStatus;
import com.elsaidi.TalebSaidi.media.domain.VideoAsset;

import java.time.Instant;
import java.util.UUID;

/**
 * Normalized public/teacher view of a video asset (MED-003, MED-004).
 */
public record VideoAssetView(
        UUID id,
        UUID teacherId,
        String provider,
        String providerVideoId,
        String title,
        Integer durationSec,
        VideoProcessingStatus status,
        String failureReason,
        UUID uploadedBy,
        Instant createdAt,
        Instant updatedAt
) {
    public static VideoAssetView fromEntity(VideoAsset entity) {
        return new VideoAssetView(
                entity.getId(),
                entity.getTeacherId(),
                entity.getProvider(),
                entity.getProviderVideoId(),
                entity.getTitle(),
                entity.getDurationSec(),
                entity.getStatus(),
                entity.getFailureReason(),
                entity.getUploadedBy(),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }
}
