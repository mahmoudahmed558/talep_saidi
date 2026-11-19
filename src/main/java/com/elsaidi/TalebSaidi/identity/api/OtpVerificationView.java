package com.elsaidi.TalebSaidi.identity.api;

import com.elsaidi.TalebSaidi.identity.domain.OtpPurpose;
import com.elsaidi.TalebSaidi.identity.domain.PhoneNormalizer;

import java.time.Instant;
import java.util.UUID;

/**
 * Immutable confirmation record returned upon successful, single-use OTP verification (ID-003).
 */
public record OtpVerificationView(
        UUID challengeId,
        String normalizedPhone,
        OtpPurpose purpose,
        Instant consumedAt
) {
    public String maskedPhone() {
        return PhoneNormalizer.maskSafe(normalizedPhone);
    }

    @Override
    public String toString() {
        return "OtpVerificationView{" +
                "challengeId=" + challengeId +
                ", phone='" + maskedPhone() + '\'' +
                ", purpose=" + purpose +
                ", consumedAt=" + consumedAt +
                '}';
    }
}
