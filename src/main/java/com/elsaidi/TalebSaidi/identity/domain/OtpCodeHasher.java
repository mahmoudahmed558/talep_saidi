package com.elsaidi.TalebSaidi.identity.domain;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Objects;

/**
 * Cryptographic OTP generator and context-bound HMAC-SHA256 hasher (ID-003).
 * <p>
 * Security properties:
 * <ul>
 *     <li>Uses {@link SecureRandom} (CSPRNG) for unpredictable numeric OTP generation.</li>
 *     <li>Never stores or logs raw OTP codes; computes a 64-character hex HMAC-SHA256 digest.</li>
 *     <li>Binds the hash to {@code normalizedPhone + ":" + purpose + ":" + code} so an OTP hash
 *         cannot be transplanted across phone numbers or purposes, and rainbow tables against
 *         6-digit codes are defeated by the server HMAC key.</li>
 *     <li>Uses constant-time byte comparison ({@link MessageDigest#isEqual}) to prevent timing side-channels.</li>
 * </ul>
 */
public final class OtpCodeHasher {

    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private OtpCodeHasher() {
    }

    /**
     * Generates a cryptographically random numeric OTP string of the requested length (e.g., 6 digits).
     */
    public static String generateNumericCode(int length) {
        if (length < 4 || length > 10) {
            throw new IllegalArgumentException("OTP length must be between 4 and 10 digits");
        }
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append(SECURE_RANDOM.nextInt(10));
        }
        return sb.toString();
    }

    /**
     * Normalizes a candidate OTP code by trimming whitespace and converting Arabic-Indic / Persian numerals
     * to standard ASCII digits. Rejects non-numeric or blank codes.
     */
    public static String normalizeCandidateCode(String rawCode) {
        if (rawCode == null || rawCode.isBlank()) {
            throw new BusinessException(ErrorCode.OTP_INVALID_OR_EXPIRED, "OTP code must not be blank");
        }
        String ascii = PhoneNormalizer.toAsciiDigits(rawCode.trim());
        if (!ascii.matches("^[0-9]{4,10}$")) {
            throw new BusinessException(ErrorCode.OTP_INVALID_OR_EXPIRED, "OTP code format is invalid");
        }
        return ascii;
    }

    /**
     * Computes a 64-character lowercase hex HMAC-SHA256 digest bound to (phone, purpose, code).
     */
    public static String hash(String normalizedPhone, OtpPurpose purpose, String rawCode, String hmacSecret) {
        Objects.requireNonNull(normalizedPhone, "normalizedPhone must not be null");
        Objects.requireNonNull(purpose, "purpose must not be null");
        if (hmacSecret == null || hmacSecret.isBlank()) {
            throw new IllegalArgumentException("hmacSecret must not be blank");
        }
        String cleanCode = normalizeCandidateCode(rawCode);
        String payload = normalizedPhone + ":" + purpose.name() + ":" + cleanCode;

        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            SecretKeySpec keySpec = new SecretKeySpec(hmacSecret.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM);
            mac.init(keySpec);
            byte[] digest = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Failed to compute HMAC-SHA256 for OTP challenge", ex);
        }
    }

    /**
     * Verifies a candidate OTP code against the stored 64-character hex hash in constant time.
     */
    public static boolean matches(
            String storedCodeHash,
            String normalizedPhone,
            OtpPurpose purpose,
            String candidateCode,
            String hmacSecret) {
        if (storedCodeHash == null || storedCodeHash.length() != 64 || candidateCode == null || candidateCode.isBlank()) {
            return false;
        }
        final String cleanCandidate;
        try {
            cleanCandidate = normalizeCandidateCode(candidateCode);
        } catch (BusinessException ex) {
            return false;
        }

        String computedHash = hash(normalizedPhone, purpose, cleanCandidate, hmacSecret);
        byte[] expectedBytes = storedCodeHash.getBytes(StandardCharsets.UTF_8);
        byte[] actualBytes = computedHash.getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(expectedBytes, actualBytes);
    }
}
