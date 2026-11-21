package com.elsaidi.TalebSaidi.media.application;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Short-lived browser direct-upload ticket returned by {@link VideoProvider#createUpload} (MED-002).
 * <p>
 * Security invariant: {@code uploadHeaders} may contain short-lived upload signatures scoped to a single
 * video upload, NEVER raw master/library API keys. {@link #toString()} redacts header values.
 */
public record UploadTicket(
        String providerName,
        String providerVideoId,
        UploadProtocol protocol,
        String uploadUrl,
        Instant expiresAt,
        Map<String, String> uploadHeaders
) {
    public UploadTicket {
        if (providerName == null || providerName.isBlank()) {
            throw new IllegalArgumentException("providerName must not be blank");
        }
        if (providerVideoId == null || providerVideoId.isBlank()) {
            throw new IllegalArgumentException("providerVideoId must not be blank");
        }
        Objects.requireNonNull(protocol, "protocol must not be null");
        if (uploadUrl == null || uploadUrl.isBlank()) {
            throw new IllegalArgumentException("uploadUrl must not be blank");
        }
        Objects.requireNonNull(expiresAt, "expiresAt must not be null");
        uploadHeaders = uploadHeaders == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(uploadHeaders));
    }

    @Override
    public String toString() {
        return "UploadTicket{"
                + "providerName='" + providerName + '\''
                + ", providerVideoId='" + providerVideoId + '\''
                + ", protocol=" + protocol
                + ", uploadUrl='" + uploadUrl + '\''
                + ", expiresAt=" + expiresAt
                + ", uploadHeaderKeys=" + uploadHeaders.keySet()
                + '}';
    }
}
