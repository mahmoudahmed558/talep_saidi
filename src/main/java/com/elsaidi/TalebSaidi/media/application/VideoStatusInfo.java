package com.elsaidi.TalebSaidi.media.application;

import java.util.List;
import java.util.Objects;

/**
 * Provider-agnostic processing status and media metadata snapshot (MED-002).
 */
public record VideoStatusInfo(
        String providerName,
        String providerVideoId,
        VideoProcessingStatus status,
        Integer encodeProgressPercent,
        Integer durationSec,
        Long storageSizeBytes,
        List<String> availableResolutions,
        String failureReason
) {
    public VideoStatusInfo {
        if (providerName == null || providerName.isBlank()) {
            throw new IllegalArgumentException("providerName must not be blank");
        }
        if (providerVideoId == null || providerVideoId.isBlank()) {
            throw new IllegalArgumentException("providerVideoId must not be blank");
        }
        Objects.requireNonNull(status, "status must not be null");
        availableResolutions = availableResolutions == null ? List.of() : List.copyOf(availableResolutions);
    }
}
