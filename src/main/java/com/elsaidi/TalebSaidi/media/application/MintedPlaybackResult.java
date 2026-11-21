package com.elsaidi.TalebSaidi.media.application;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Provider-agnostic minted playback response returned by {@link VideoPlaybackService} (MED-005).
 * {@link #toString()} redacts {@code hlsUrl} so signed playback tokens can never leak into logs.
 */
public record MintedPlaybackResult(
        UUID videoAssetId,
        String providerName,
        String hlsUrl,
        Instant expiresAt,
        long ttlSeconds,
        Integer durationSec,
        boolean perSegmentUserIdentityEnforced
) {
    public MintedPlaybackResult {
        Objects.requireNonNull(videoAssetId, "videoAssetId must not be null");
        Objects.requireNonNull(providerName, "providerName must not be null");
        Objects.requireNonNull(hlsUrl, "hlsUrl must not be null");
        Objects.requireNonNull(expiresAt, "expiresAt must not be null");
    }

    @Override
    public String toString() {
        return "MintedPlaybackResult{"
                + "videoAssetId=" + videoAssetId
                + ", providerName='" + providerName + '\''
                + ", hlsUrl='[REDACTED_SIGNED_URL]'"
                + ", expiresAt=" + expiresAt
                + ", ttlSeconds=" + ttlSeconds
                + ", durationSec=" + durationSec
                + ", perSegmentUserIdentityEnforced=" + perSegmentUserIdentityEnforced
                + '}';
    }
}
