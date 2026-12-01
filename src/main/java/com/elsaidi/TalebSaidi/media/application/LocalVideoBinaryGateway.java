package com.elsaidi.TalebSaidi.media.application;

import java.io.InputStream;

/**
 * Outbound SPI in {@code media.application} isolating local binary video upload validation and
 * RFC 9110 HTTP Range byte-slice reading behind {@code media.infrastructure.video} (ArchUnit QA-009).
 */
public interface LocalVideoBinaryGateway {

    /**
     * Verifies an upload signature minted by the local video provider before accepting bytes.
     */
    boolean verifyUploadSignature(String providerVideoId, long expiresUnix, String signature);

    /**
     * Verifies a short-lived playback token minted by the local video provider (including revocation check).
     */
    boolean verifyPlaybackToken(String providerVideoId, String token, String expiresRaw, String country, java.time.Instant atTime);

    /**
     * Streams incoming video bytes to private disk storage outside the public web root, enforces size limits,
     * validates MP4/WebM container magic bytes + duration/codec, and promotes the file only if valid.
     */
    VideoContainerMetadata storeAndValidateUpload(String providerVideoId, String contentType, InputStream inputStream);

    /**
     * Returns metadata for an already stored local video file, or throws if missing.
     */
    StoredLocalVideoSlice openStoredVideoInfo(String providerVideoId);

    /**
     * Reads an exact byte slice {@code [start..end]} inclusive from private disk storage for HTTP 206 streaming.
     */
    byte[] readByteRange(String providerVideoId, long startInclusive, int length);

    /**
     * Deletes any stored or partial file for {@code providerVideoId}.
     */
    void deleteStoredBinary(String providerVideoId);

    record StoredLocalVideoSlice(
            String providerVideoId,
            long totalSizeBytes,
            String contentType
    ) {
    }
}
