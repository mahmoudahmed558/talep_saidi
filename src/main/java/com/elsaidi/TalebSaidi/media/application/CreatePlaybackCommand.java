package com.elsaidi.TalebSaidi.media.application;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * Provider-agnostic playback signing request (MED-002, MED-005, LRN-004).
 *
 * <p>When {@code hardMaxExpiresAt} is supplied (e.g., from an enrollment's {@code expiresAt}),
 * providers MUST ensure the signed playback URL never outlives {@code hardMaxExpiresAt}.</p>
 */
public record CreatePlaybackCommand(
        String providerVideoId,
        Duration requestedTtl,
        String viewerRef,
        String allowedCountryCode,
        Instant hardMaxExpiresAt
) {
    public CreatePlaybackCommand {
        if (providerVideoId == null || providerVideoId.isBlank()) {
            throw new IllegalArgumentException("providerVideoId must not be blank");
        }
        providerVideoId = providerVideoId.trim();
        if (requestedTtl != null && (requestedTtl.isZero() || requestedTtl.isNegative())) {
            throw new IllegalArgumentException("requestedTtl must be positive");
        }
        viewerRef = (viewerRef == null || viewerRef.isBlank()) ? "anonymous" : viewerRef.trim();
        allowedCountryCode = (allowedCountryCode == null || allowedCountryCode.isBlank())
                ? null
                : allowedCountryCode.trim().toUpperCase();
    }

    public CreatePlaybackCommand(
            String providerVideoId,
            Duration requestedTtl,
            String viewerRef,
            String allowedCountryCode) {
        this(providerVideoId, requestedTtl, viewerRef, allowedCountryCode, null);
    }

    public static CreatePlaybackCommand of(String providerVideoId, Duration requestedTtl, String viewerRef) {
        return new CreatePlaybackCommand(providerVideoId, requestedTtl, viewerRef, null, null);
    }
}
