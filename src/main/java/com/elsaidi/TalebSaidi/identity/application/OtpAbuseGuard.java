package com.elsaidi.TalebSaidi.identity.application;

import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.common.security.RequestIpHolder;
import com.elsaidi.TalebSaidi.identity.domain.PhoneNormalizer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;

/**
 * Guards OTP issuance against SMS pumping and abuse BEFORE any SMS provider call is made (ID-012).
 * Enforces:
 * <ol>
 *     <li>Emergency circuit breaker ({@code app.rate-limit.otp-circuit-breaker-open} or live admin toggle).</li>
 *     <li>Global daily SMS cap ({@code app.rate-limit.otp-global-daily-cap}).</li>
 *     <li>Per-phone hourly limit (default {@code 3/hour/number}).</li>
 *     <li>Per-IP hourly limit (default {@code 15/hour/IP}).</li>
 * </ol>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OtpAbuseGuard {

    private final RateLimitStore rateLimitStore;
    private final AppProperties appProperties;

    private volatile Boolean runtimeCircuitBreakerOverride;
    private volatile Instant circuitBreakerUpdatedAt;
    private volatile UUID circuitBreakerUpdatedBy;
    private volatile String circuitBreakerReason;

    public boolean isCircuitBreakerOpen() {
        Boolean override = this.runtimeCircuitBreakerOverride;
        return override != null ? override : appProperties.getRateLimit().isOtpCircuitBreakerOpen();
    }

    public Instant getCircuitBreakerUpdatedAt() {
        return circuitBreakerUpdatedAt;
    }

    public UUID getCircuitBreakerUpdatedBy() {
        return circuitBreakerUpdatedBy;
    }

    public String getCircuitBreakerReason() {
        return circuitBreakerReason;
    }

    public synchronized void updateCircuitBreakerState(boolean open, UUID actorId, String reason, Instant updatedAt) {
        this.runtimeCircuitBreakerOverride = open;
        this.appProperties.getRateLimit().setOtpCircuitBreakerOpen(open);
        this.circuitBreakerUpdatedBy = actorId;
        this.circuitBreakerReason = reason;
        this.circuitBreakerUpdatedAt = updatedAt;
    }

    public void checkBeforeDispatch(String normalizedPhone) {
        AppProperties.RateLimitProperties props = appProperties.getRateLimit();
        if (!props.isEnabled()) {
            return;
        }
        String maskedPhone = PhoneNormalizer.maskSafe(normalizedPhone);
        String clientIp = RequestIpHolder.get();

        // 1. Emergency circuit breaker
        if (isCircuitBreakerOpen()) {
            log.error("SECURITY_ALERT=OTP_CIRCUIT_BREAKER_OPEN phone={} clientIp={}", maskedPhone, clientIp);
            throw new BusinessException(
                    ErrorCode.OTP_RATE_LIMITED,
                    "OTP dispatch is temporarily paused for protection. Please try again later"
            );
        }

        // 2. Per-phone hourly limit (3/hour/number per specification)
        RateLimitStore.RateLimitDecision phoneDecision = rateLimitStore.tryConsume(
                "otp:phone:" + normalizedPhone,
                props.getOtpPerPhonePerHour(),
                Duration.ofHours(1)
        );
        if (!phoneDecision.allowed()) {
            log.warn("SECURITY_ALERT=OTP_PHONE_HOURLY_LIMIT_EXCEEDED phone={} count={} limit={} retryAfter={}s",
                    maskedPhone, phoneDecision.currentCount(), phoneDecision.limit(), phoneDecision.retryAfterSeconds());
            throw new BusinessException(
                    ErrorCode.OTP_RATE_LIMITED,
                    "Too many OTP requests for this phone number. Please wait before trying again"
            );
        }

        // 3. Per-IP hourly limit (when invoked via HTTP)
        if (clientIp != null && !clientIp.isBlank()) {
            RateLimitStore.RateLimitDecision ipDecision = rateLimitStore.tryConsume(
                    "otp:ip:" + clientIp,
                    props.getOtpPerIpPerHour(),
                    Duration.ofHours(1)
            );
            if (!ipDecision.allowed()) {
                log.warn("SECURITY_ALERT=OTP_IP_HOURLY_LIMIT_EXCEEDED clientIp={} phone={} count={} limit={}",
                        clientIp, maskedPhone, ipDecision.currentCount(), ipDecision.limit());
                throw new BusinessException(
                        ErrorCode.OTP_RATE_LIMITED,
                        "Too many OTP requests from this network. Please try again later"
                );
            }
        }

        // 4. Global daily SMS cap / circuit breaker
        String dayKey = "otp:global:daily:" + LocalDate.now(ZoneOffset.UTC);
        RateLimitStore.RateLimitDecision globalDecision = rateLimitStore.tryConsume(
                dayKey,
                props.getOtpGlobalDailyCap(),
                Duration.ofHours(24)
        );
        if (!globalDecision.allowed()) {
            log.error("SECURITY_ALERT=OTP_GLOBAL_DAILY_CAP_EXCEEDED day={} count={} cap={}",
                    dayKey, globalDecision.currentCount(), globalDecision.limit());
            throw new BusinessException(
                    ErrorCode.OTP_RATE_LIMITED,
                    "Daily SMS verification limit reached. Please contact support"
            );
        }
    }
}
