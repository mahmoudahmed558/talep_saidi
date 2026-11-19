package com.elsaidi.TalebSaidi.identity.api;

import com.elsaidi.TalebSaidi.identity.domain.OtpPurpose;
import com.elsaidi.TalebSaidi.identity.domain.PhoneNormalizer;

import java.time.Instant;
import java.util.UUID;

/**
 * Public response record returned to clients upon requesting an OTP verification code (ID-004).
 * <p>
 * Security invariants:
 * <ul>
 *     <li>Never includes the plaintext OTP code.</li>
 *     <li>Phone number is masked ({@code +2010****5678}).</li>
 *     <li>Provides challenge metadata (cooldown, expiry, status).</li>
 * </ul>
 */
public record OtpDeliveryView(
        UUID challengeId,
        String maskedPhone,
        OtpPurpose purpose,
        String status,
        int resendCooldownSeconds,
        Instant expiresAt
) {
    public static OtpDeliveryView of(UUID challengeId, String normalizedPhone, OtpPurpose purpose, String status, int cooldownSeconds, Instant expiresAt) {
        return new OtpDeliveryView(
                challengeId,
                PhoneNormalizer.maskSafe(normalizedPhone),
                purpose,
                status,
                cooldownSeconds,
                expiresAt
        );
    }
}
