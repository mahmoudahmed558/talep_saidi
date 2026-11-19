package com.elsaidi.TalebSaidi.identity.application;

import com.elsaidi.TalebSaidi.identity.domain.PhoneNormalizer;

import java.time.Instant;

/**
 * Result record produced by {@link SmsProvider} upon OTP dispatch attempt (ID-004).
 * <p>
 * Security invariants:
 * <ul>
 *     <li>Never contains plaintext OTP codes or API secrets.</li>
 *     <li>Phone number is always masked ({@link PhoneNormalizer#maskSafe}) in logs and views.</li>
 *     <li>Provides structured status (e.g. DELIVERED, FAILED, TIMEOUT, RATE_LIMITED) for auditing.</li>
 * </ul>
 */
public record SmsSendResult(
        boolean success,
        String providerName,
        String providerMessageId,
        String status,
        String errorMessage,
        String maskedPhone,
        Instant dispatchedAt
) {
    public static SmsSendResult success(String providerName, String providerMessageId, String normalizedPhone) {
        return new SmsSendResult(
                true,
                providerName,
                providerMessageId,
                "DELIVERED",
                null,
                PhoneNormalizer.maskSafe(normalizedPhone),
                Instant.now()
        );
    }

    public static SmsSendResult failure(String providerName, String normalizedPhone, String status, String errorMessage) {
        return new SmsSendResult(
                false,
                providerName,
                null,
                status != null ? status : "FAILED",
                errorMessage,
                PhoneNormalizer.maskSafe(normalizedPhone),
                Instant.now()
        );
    }

    @Override
    public String toString() {
        return "SmsSendResult{" +
                "success=" + success +
                ", provider='" + providerName + '\'' +
                ", messageId='" + providerMessageId + '\'' +
                ", status='" + status + '\'' +
                ", phone='" + maskedPhone + '\'' +
                ", dispatchedAt=" + dispatchedAt +
                (errorMessage != null ? ", error='" + errorMessage + '\'' : "") +
                '}';
    }
}
