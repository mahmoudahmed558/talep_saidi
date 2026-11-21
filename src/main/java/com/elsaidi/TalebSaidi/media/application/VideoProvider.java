package com.elsaidi.TalebSaidi.media.application;

/**
 * Provider-agnostic outbound SPI isolating Taleb Saidi LMS from any single external video vendor
 * (MED-002, D-005, ADR-006 / D-027).
 * <p>
 * All other modules (such as {@code catalog} and {@code learning}) interact only with media services
 * or this interface using opaque {@code providerVideoId} handles — never vendor-specific SDKs, DTOs,
 * headers, or credentials.
 */
public interface VideoProvider {

    /**
     * Canonical short name stored in {@code video_assets.provider} (e.g., {@code "bunny"}, {@code "mock"}).
     */
    String getProviderName();

    /**
     * Reserves a remote video asset and mints a short-lived direct browser upload ticket
     * (never exposing master API secrets to clients).
     */
    UploadTicket createUpload(CreateUploadCommand command);

    /**
     * Retrieves the current remote encoding status and normalized media metadata for a video asset.
     */
    VideoStatusInfo getStatus(String providerVideoId);

    /**
     * Mints a short-lived signed HLS playback URL covering master manifest, media playlists, and segments.
     */
    PlaybackInfo createPlayback(CreatePlaybackCommand command);

    /**
     * Cryptographically verifies whether a previously minted signed HLS URL is valid for
     * {@code expectedProviderVideoId}, untampered, and not expired at {@code atTime} (MED-005).
     */
    boolean verifyPlaybackUrl(String hlsUrl, String expectedProviderVideoId, java.time.Instant atTime);

    /**
     * Permanently deletes a remote video asset from the provider. Implementations must be idempotent
     * when the remote asset has already been removed.
     */
    void delete(String providerVideoId);

    /**
     * Transitions a remote video asset into an archived state at the provider without destroying it.
     */
    VideoArchiveResult archive(String providerVideoId);

    /**
     * Verifies a webhook callback's cryptographic signature against the exact raw request body bytes
     * using constant-time comparison.
     */
    boolean verifyWebhookSignature(byte[] rawPayload, String signatureHeader);
}
