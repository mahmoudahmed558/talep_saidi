package com.elsaidi.TalebSaidi.media.application;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Decoupled command passed from {@code catalog} into {@code media.application} to mint a short-lived
 * signed HLS playback URL after publishing, enrollment, session, and device checks have passed
 * (MED-005, LRN-004).
 */
public record MintPlaybackRequest(
        UUID videoAssetId,
        UUID expectedTeacherId,
        UUID lessonId,
        UUID courseId,
        String viewerRef,
        boolean freePreview,
        Instant enrollmentExpiresAt
) {
    public MintPlaybackRequest {
        Objects.requireNonNull(videoAssetId, "videoAssetId must not be null");
        Objects.requireNonNull(expectedTeacherId, "expectedTeacherId must not be null");
        Objects.requireNonNull(lessonId, "lessonId must not be null");
        Objects.requireNonNull(courseId, "courseId must not be null");
        viewerRef = (viewerRef == null || viewerRef.isBlank()) ? "guest" : viewerRef.trim();
    }

    public MintPlaybackRequest(
            UUID videoAssetId,
            UUID expectedTeacherId,
            UUID lessonId,
            UUID courseId,
            String viewerRef,
            boolean freePreview) {
        this(videoAssetId, expectedTeacherId, lessonId, courseId, viewerRef, freePreview, null);
    }
}
