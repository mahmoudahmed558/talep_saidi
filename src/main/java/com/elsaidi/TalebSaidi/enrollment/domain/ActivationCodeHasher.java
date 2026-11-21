package com.elsaidi.TalebSaidi.enrollment.domain;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;

/**
 * Domain-separated keyed HMAC-SHA256 hasher for activation codes (ENR-002, V003 {@code CHAR(64)}).
 *
 * <p><strong>Security invariant:</strong> Plaintext activation codes are NEVER stored in PostgreSQL.
 * Only the 64-character lowercase hex HMAC-SHA256 digest is persisted in {@code activation_codes.code_hash},
 * protecting stored codes even if database backups are exposed.</p>
 */
public final class ActivationCodeHasher {

    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final String DOMAIN_PREFIX = "taleb-saidi:activation-code:v1:";
    private static final HexFormat LOWER_HEX = HexFormat.of();

    private ActivationCodeHasher() {
    }

    /**
     * Normalizes {@code rawOrFormattedCode} and computes its 64-char hex HMAC-SHA256 digest.
     */
    public static String hash(String rawOrFormattedCode, String hmacSecret) {
        if (hmacSecret == null || hmacSecret.isBlank()) {
            throw new IllegalArgumentException("hmacSecret must not be blank");
        }
        String canonical = ActivationCodeGenerator.normalize(rawOrFormattedCode);
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(hmacSecret.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM));
            byte[] digest = mac.doFinal((DOMAIN_PREFIX + canonical).getBytes(StandardCharsets.UTF_8));
            return LOWER_HEX.formatHex(digest);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("HMAC-SHA256 algorithm unavailable", ex);
        }
    }

    /**
     * Constant-time verification comparing a candidate raw code against a stored {@code CHAR(64)} hash.
     */
    public static boolean matches(String rawOrFormattedCode, String storedHashHex, String hmacSecret) {
        if (storedHashHex == null || storedHashHex.length() != 64) {
            return false;
        }
        String computed = hash(rawOrFormattedCode, hmacSecret);
        return MessageDigest.isEqual(
                computed.getBytes(StandardCharsets.UTF_8),
                storedHashHex.trim().toLowerCase().getBytes(StandardCharsets.UTF_8)
        );
    }
}
