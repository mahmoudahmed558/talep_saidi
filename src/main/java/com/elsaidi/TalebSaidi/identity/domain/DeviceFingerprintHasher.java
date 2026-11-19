package com.elsaidi.TalebSaidi.identity.domain;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;

/**
 * Computes a user-bound HMAC-SHA256 fingerprint hash ({@code CHAR(64)}) so raw client device
 * identifiers or browser/hardware metadata are never stored in {@code devices} (ID-010, D-012).
 */
public final class DeviceFingerprintHasher {

    private static final String HMAC_ALGORITHM = "HmacSHA256";

    private DeviceFingerprintHasher() {
    }

    public static String hash(UUID userId, String rawFingerprint, String pepper) {
        Objects.requireNonNull(userId, "userId must not be null");
        if (rawFingerprint == null || rawFingerprint.isBlank()) {
            throw new IllegalArgumentException("rawFingerprint must not be blank");
        }
        if (pepper == null || pepper.isBlank()) {
            throw new IllegalArgumentException("pepper must not be blank");
        }
        String normalized = rawFingerprint.trim();
        String payload = userId + ":" + normalized;
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(pepper.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM));
            return HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Failed to hash device fingerprint", ex);
        }
    }
}
