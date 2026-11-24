package com.elsaidi.TalebSaidi.identity.api;

import java.time.Instant;
import java.util.UUID;

/**
 * Snapshot of OTP rate-limiting caps, daily SMS consumption, and emergency circuit breaker status (AD-05).
 */
public record OtpSecurityControlsView(
        boolean rateLimitingEnabled,
        boolean circuitBreakerOpen,
        int otpPerPhonePerHour,
        int otpPerIpPerHour,
        int otpGlobalDailyCap,
        long currentGlobalDailyCount,
        Instant circuitBreakerUpdatedAt,
        UUID circuitBreakerUpdatedBy,
        String circuitBreakerReason
) {
}
