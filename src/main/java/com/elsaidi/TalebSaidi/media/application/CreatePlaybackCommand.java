package com.elsaidi.TalebSaidi.media.application;

import java.time.Duration;

/**
 * Provider-agnostic request to mint a short-lived signed HLS playback URL (MED-002, D-005).
 */
public record CreatePlaybackCommand(
        String providerVideoId,
        Duration requestedTtl,
        String viewerRef,
        String allowedCountryCode
) {
    public CreatePlaybackCommand {
        if (providerVideoId == null || providerVideoId.isBlank()) {
            throw new IllegalArgumentException("providerVideoId must not be blank");
        }
        providerVideoId = providerVideoId.trim();
        if (requestedTtl != null && (requestedTtl.isZero() || requestedTtl.isNegative())) {
            throw new IllegalArgumentException("requestedTtl must be positive when specified");
        }
        if (allowedCountryCode != null) {
            allowedCountryCode = allowedCountryCode.trim().toUpperCase();
            if (allowedCountryCode.isEmpty()) {
                allowedCountryCode = null;
            }
        }
    }

    public static CreatePlaybackCommand of(String providerVideoId, Duration requestedTtl, String viewerRef) {
        return new CreatePlaybackCommand(providerVideoId, requestedTtl, viewerRef, null);
    }
}
