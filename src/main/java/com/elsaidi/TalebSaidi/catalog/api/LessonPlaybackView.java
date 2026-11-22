package com.elsaidi.TalebSaidi.catalog.api;

import com.elsaidi.TalebSaidi.media.application.VideoWatermarkView;

import java.time.Instant;
import java.util.UUID;

/**
 * Signed HLS playback authorization response for a lesson (MED-005, MED-007).
 * <p>
 * Security: {@link #toString()} redacts {@code hlsUrl} to prevent signed playback tokens from appearing in logs.
 * {@code providerVideoId} is intentionally omitted so internal lesson/asset IDs remain decoupled from provider handles.
 * Contains dynamic {@link VideoWatermarkView} carrying authenticated student identity and moving interval (MED-007).
 */
public record LessonPlaybackView(
        UUID lessonId,
        UUID courseId,
        UUID videoAssetId,
        String providerName,
        String hlsUrl,
        Instant expiresAt,
        long ttlSeconds,
        Integer durationSec,
        boolean freePreview,
        boolean perSegmentUserIdentityEnforced,
        VideoWatermarkView watermark
) {
    public LessonPlaybackView(
            UUID lessonId,
            UUID courseId,
            UUID videoAssetId,
            String providerName,
            String hlsUrl,
            Instant expiresAt,
            long ttlSeconds,
            Integer durationSec,
            boolean freePreview,
            boolean perSegmentUserIdentityEnforced
    ) {
        this(lessonId, courseId, videoAssetId, providerName, hlsUrl, expiresAt, ttlSeconds,
                durationSec, freePreview, perSegmentUserIdentityEnforced, null);
    }

    @Override
    public String toString() {
        return "LessonPlaybackView{"
                + "lessonId=" + lessonId
                + ", courseId=" + courseId
                + ", videoAssetId=" + videoAssetId
                + ", providerName='" + providerName + '\''
                + ", hlsUrl='[REDACTED_SIGNED_URL]'"
                + ", expiresAt=" + expiresAt
                + ", ttlSeconds=" + ttlSeconds
                + ", durationSec=" + durationSec
                + ", freePreview=" + freePreview
                + ", perSegmentUserIdentityEnforced=" + perSegmentUserIdentityEnforced
                + ", watermark=" + watermark
                + '}';
    }
}
