package com.elsaidi.TalebSaidi.media.application;

import java.util.UUID;

/**
 * Module-boundary DTO exposing minimal video asset metadata from {@code media} to {@code catalog}
 * and {@code learning} without leaking internal JPA entities or vendor infrastructure (CAT-003, MED-002).
 */
public record VideoAssetSummary(
        UUID assetId,
        UUID teacherId,
        VideoProcessingStatus status,
        Integer durationSec,
        String title
) {
    public boolean isReady() {
        return status == VideoProcessingStatus.READY;
    }

    public boolean isFailed() {
        return status == VideoProcessingStatus.FAILED;
    }
}
