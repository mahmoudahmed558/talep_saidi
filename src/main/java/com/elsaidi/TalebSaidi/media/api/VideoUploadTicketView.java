package com.elsaidi.TalebSaidi.media.api;

import com.elsaidi.TalebSaidi.media.application.UploadProtocol;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Client view containing short-lived direct upload credentials and endpoints (MED-003).
 *
 * <p><strong>Security invariant:</strong> Contains only short-lived presigned upload tokens scoped
 * to this specific video ID. Never leaks master API keys or secrets.</p>
 */
public record VideoUploadTicketView(
        UUID assetId,
        String provider,
        String providerVideoId,
        String uploadUrl,
        UploadProtocol protocol,
        Instant expiresAt,
        Map<String, String> uploadHeaders
) {
}
