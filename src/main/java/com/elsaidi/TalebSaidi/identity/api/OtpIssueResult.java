package com.elsaidi.TalebSaidi.identity.api;

import com.elsaidi.TalebSaidi.identity.domain.OtpPurpose;
import com.elsaidi.TalebSaidi.identity.domain.PhoneNormalizer;

import java.time.Instant;
import java.util.UUID;

/**
 * Result returned when a new OTP challenge is issued (ID-003).
 * <p>
 * Carries {@code plainCode} in memory strictly for immediate handoff to the SMS/OTP delivery provider (ID-004);
 * {@code plainCode} is never persisted to PostgreSQL and is masked in {@link #toString()} to prevent
 * accidental exposure in logs.
 */
public record OtpIssueResult(
        UUID challengeId,
        String normalizedPhone,
        OtpPurpose purpose,
        String plainCode,
        Instant createdAt,
        Instant expiresAt,
        int resendCooldownSeconds
) {
    public String maskedPhone() {
        return PhoneNormalizer.maskSafe(normalizedPhone);
    }

    @Override
    public String toString() {
        return "OtpIssueResult{" +
                "challengeId=" + challengeId +
                ", phone='" + maskedPhone() + '\'' +
                ", purpose=" + purpose +
                ", plainCode='******'" +
                ", createdAt=" + createdAt +
                ", expiresAt=" + expiresAt +
                ", resendCooldownSeconds=" + resendCooldownSeconds +
                '}';
    }
}
