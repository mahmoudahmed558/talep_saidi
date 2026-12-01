package com.elsaidi.TalebSaidi.media.api;

import com.elsaidi.TalebSaidi.media.application.VideoProcessingStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * Super Admin media pipeline monitor row exposing status, age in current state, failure reason,
 * and tenant ownership without leaking private storage credentials (Wave 07 — ISS-01).
 */
public record AdminMediaAssetView(
        UUID assetId,
        UUID teacherId,
        String teacherDisplayName,
        String title,
        String provider,
        VideoProcessingStatus status,
        Integer durationSec,
        String failureReason,
        long ageMinutes,
        boolean stale,
        Instant createdAt,
        Instant updatedAt
) {
}
