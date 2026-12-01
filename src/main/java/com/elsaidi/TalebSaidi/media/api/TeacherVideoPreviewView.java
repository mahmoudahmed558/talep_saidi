package com.elsaidi.TalebSaidi.media.api;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.UUID;

/**
 * Short-lived teacher/moderator preview playback ticket for a {@code READY} video in the Video Library.
 */
public record TeacherVideoPreviewView(
        UUID assetId,
        String provider,
        @JsonProperty("playbackUrl") String playbackUrl,
        Instant expiresAt,
        Integer durationSec
) {
    @Override
    public String toString() {
        return "TeacherVideoPreviewView{assetId=" + assetId
                + ", provider='" + provider + "', playbackUrl='[REDACTED_SIGNED_URL]', expiresAt=" + expiresAt + '}';
    }
}
