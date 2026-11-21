package com.elsaidi.TalebSaidi.media.application;

import java.time.Instant;
import java.util.Objects;

/**
 * Result of archiving a remote video asset via {@link VideoProvider#archive} (MED-002).
 */
public record VideoArchiveResult(
        String providerName,
        String providerVideoId,
        boolean archived,
        Instant archivedAt,
        String detail
) {
    public VideoArchiveResult {
        if (providerName == null || providerName.isBlank()) {
            throw new IllegalArgumentException("providerName must not be blank");
        }
        if (providerVideoId == null || providerVideoId.isBlank()) {
            throw new IllegalArgumentException("providerVideoId must not be blank");
        }
        Objects.requireNonNull(archivedAt, "archivedAt must not be null");
    }
}
