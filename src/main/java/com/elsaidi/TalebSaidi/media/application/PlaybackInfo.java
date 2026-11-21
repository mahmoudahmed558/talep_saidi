package com.elsaidi.TalebSaidi.media.application;

import java.time.Instant;
import java.util.Objects;

/**
 * Short-lived signed HLS playback response from {@link VideoProvider#createPlayback} (MED-002).
 * <p>
 * Security transparency: {@code perSegmentUserIdentityEnforced} explicitly reports whether the underlying
 * CDN edge validates internal platform user/session identity on each segment request (false for standard
 * edge-signed CDN tokens where enforcement happens at URL mint time + TTL + Domain/Geo locks).
 * {@link #toString()} redacts the signed URL to avoid leaking active playback tokens into logs.
 */
public record PlaybackInfo(
        String providerName,
        String providerVideoId,
        String hlsUrl,
        Instant expiresAt,
        boolean perSegmentUserIdentityEnforced
) {
    public PlaybackInfo {
        if (providerName == null || providerName.isBlank()) {
            throw new IllegalArgumentException("providerName must not be blank");
        }
        if (providerVideoId == null || providerVideoId.isBlank()) {
            throw new IllegalArgumentException("providerVideoId must not be blank");
        }
        if (hlsUrl == null || hlsUrl.isBlank()) {
            throw new IllegalArgumentException("hlsUrl must not be blank");
        }
        Objects.requireNonNull(expiresAt, "expiresAt must not be null");
    }

    @Override
    public String toString() {
        return "PlaybackInfo{"
                + "providerName='" + providerName + '\''
                + ", providerVideoId='" + providerVideoId + '\''
                + ", hlsUrl='[REDACTED_SIGNED_URL]'"
                + ", expiresAt=" + expiresAt
                + ", perSegmentUserIdentityEnforced=" + perSegmentUserIdentityEnforced
                + '}';
    }
}
