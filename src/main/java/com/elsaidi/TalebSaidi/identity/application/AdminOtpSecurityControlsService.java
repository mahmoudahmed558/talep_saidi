package com.elsaidi.TalebSaidi.identity.application;

import com.elsaidi.TalebSaidi.common.audit.AuditTrailPublisher;
import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.identity.api.OtpSecurityControlsView;
import com.elsaidi.TalebSaidi.identity.api.UpdateOtpCircuitBreakerRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;

/**
 * Super Admin operational controls for OTP SMS anti-pumping limits and emergency circuit breaker (ID-012, AD-05).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminOtpSecurityControlsService {

    private final OtpAbuseGuard otpAbuseGuard;
    private final RateLimitStore rateLimitStore;
    private final AppProperties appProperties;
    private final AuditTrailPublisher auditTrailPublisher;

    public OtpSecurityControlsView getControlsSnapshot() {
        AppProperties.RateLimitProperties props = appProperties.getRateLimit();
        String dayKey = "otp:global:daily:" + LocalDate.now(ZoneOffset.UTC);
        long dailyUsed = rateLimitStore.peekCount(dayKey);

        return new OtpSecurityControlsView(
                props.isEnabled(),
                otpAbuseGuard.isCircuitBreakerOpen(),
                props.getOtpPerPhonePerHour(),
                props.getOtpPerIpPerHour(),
                props.getOtpGlobalDailyCap(),
                dailyUsed,
                otpAbuseGuard.getCircuitBreakerUpdatedAt(),
                otpAbuseGuard.getCircuitBreakerUpdatedBy(),
                otpAbuseGuard.getCircuitBreakerReason()
        );
    }

    public OtpSecurityControlsView updateCircuitBreaker(
            UpdateOtpCircuitBreakerRequest request,
            AuthenticatedUser actor) {
        boolean previousState = otpAbuseGuard.isCircuitBreakerOpen();
        boolean newState = Boolean.TRUE.equals(request.open());
        String cleanReason = request.reason().trim();
        Instant now = Instant.now();

        otpAbuseGuard.updateCircuitBreakerState(
                newState,
                actor != null ? actor.userId() : null,
                cleanReason,
                now
        );

        auditTrailPublisher.publishAs(
                actor != null ? actor.userId() : null,
                actor != null ? actor.role() : "SUPER_ADMIN",
                "OTP_CIRCUIT_BREAKER_TOGGLED",
                "SECURITY_CONTROLS",
                "OTP_CIRCUIT_BREAKER",
                Map.of(
                        "previousOpen", previousState,
                        "newOpen", newState,
                        "reason", cleanReason
                )
        );

        log.warn("Super Admin toggled OTP emergency circuit breaker: previousOpen={} newOpen={} actorId={} reason={}",
                previousState, newState, actor != null ? actor.userId() : null, cleanReason);

        return getControlsSnapshot();
    }
}
