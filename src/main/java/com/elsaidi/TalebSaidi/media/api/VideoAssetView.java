package com.elsaidi.TalebSaidi.media.api;

import com.elsaidi.TalebSaidi.media.application.VideoProcessingStatus;
import com.elsaidi.TalebSaidi.media.domain.VideoAsset;

import java.time.Instant;
import java.util.UUID;

/**
 * Normalized public/teacher view of a video asset (MED-003, MED-004, Wave 04 ISS-05B).
 */
public record VideoAssetView(
        UUID id,
        UUID teacherId,
        String provider,
        String providerVideoId,
        String title,
        Integer durationSec,
        String codec,
        Long sizeBytes,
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
                entity.getCodec(),
                entity.getSizeBytes(),
                entity.getStatus(),
                entity.getFailureReason(),
                entity.getUploadedBy(),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }
}
