package com.elsaidi.TalebSaidi.common.security;

import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * HTTP filter resolving the caller's client IP into {@link RequestIpHolder} and enforcing
 * per-IP rate limiting + optional CAPTCHA verification on public authentication endpoints (ID-012).
 */
@Slf4j
public class AuthRateLimitFilter extends OncePerRequestFilter {

    private final RateLimitStore rateLimitStore;
    private final CaptchaVerifier captchaVerifier;
    private final AppProperties appProperties;

    public AuthRateLimitFilter(
            RateLimitStore rateLimitStore,
            CaptchaVerifier captchaVerifier,
            AppProperties appProperties) {
        this.rateLimitStore = Objects.requireNonNull(rateLimitStore, "rateLimitStore must not be null");
        this.captchaVerifier = Objects.requireNonNull(captchaVerifier, "captchaVerifier must not be null");
        this.appProperties = Objects.requireNonNull(appProperties, "appProperties must not be null");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String clientIp = resolveClientIp(request);
        RequestIpHolder.set(clientIp);
        boolean releaseLoginSlotOnSuccess = false;
        try {
            AppProperties.RateLimitProperties props = appProperties.getRateLimit();
            if (props.isEnabled() && "POST".equalsIgnoreCase(request.getMethod())) {
                String uri = request.getRequestURI();

                if ("/api/v1/auth/login".equals(uri)) {
                    long totalCeiling = Math.max((long) props.getLoginPerIpPerMinute() * 10L, 120L);
                    RateLimitStore.RateLimitDecision totalDecision = rateLimitStore.tryConsume(
                            "ip:login:total:" + clientIp, totalCeiling, Duration.ofMinutes(1));
                    if (!totalDecision.allowed()) {
                        log.warn("SECURITY_ALERT=RATE_LIMIT_EXCEEDED endpoint=/api/v1/auth/login bucket=total clientIp={} count={} limit={}",
                                clientIp, totalDecision.currentCount(), totalDecision.limit());
                        writeError(request, response, ErrorCode.RATE_LIMIT_EXCEEDED, totalDecision.retryAfterSeconds());
                        return;
                    }

                    RateLimitStore.RateLimitDecision decision = rateLimitStore.tryConsume(
                            "ip:login:" + clientIp, props.getLoginPerIpPerMinute(), Duration.ofMinutes(1));
                    if (!decision.allowed()) {
                        log.warn("SECURITY_ALERT=RATE_LIMIT_EXCEEDED endpoint=/api/v1/auth/login clientIp={} count={} limit={}",
                                clientIp, decision.currentCount(), decision.limit());
                        writeError(request, response, ErrorCode.RATE_LIMIT_EXCEEDED, decision.retryAfterSeconds());
                        return;
                    }
                    releaseLoginSlotOnSuccess = true;
                } else if ("/api/v1/auth/register".equals(uri) || "/api/v1/auth/register/student".equals(uri)) {
                    try {
                        captchaVerifier.verifyIfRequired(request.getHeader(CaptchaVerifier.CAPTCHA_HEADER), clientIp);
                    } catch (BusinessException ex) {
                        writeError(request, response, ex.getErrorCode(), 0);
                        return;
                    }
                    RateLimitStore.RateLimitDecision decision = rateLimitStore.tryConsume(
                            "ip:register:" + clientIp, props.getRegisterPerIpPerHour(), Duration.ofHours(1));
                    if (!decision.allowed()) {
                        log.warn("SECURITY_ALERT=RATE_LIMIT_EXCEEDED endpoint={} clientIp={} count={} limit={}",
                                uri, clientIp, decision.currentCount(), decision.limit());
                        writeError(request, response, ErrorCode.RATE_LIMIT_EXCEEDED, decision.retryAfterSeconds());
                        return;
                    }
                } else if ("/api/v1/auth/register/resend-otp".equals(uri) || "/api/v1/auth/password/forgot".equals(uri)) {
                    try {
                        captchaVerifier.verifyIfRequired(request.getHeader(CaptchaVerifier.CAPTCHA_HEADER), clientIp);
                    } catch (BusinessException ex) {
                        writeError(request, response, ex.getErrorCode(), 0);
                        return;
                    }
                    if ("/api/v1/auth/password/forgot".equals(uri)) {
                        RateLimitStore.RateLimitDecision decision = rateLimitStore.tryConsume(
                                "ip:pwforgot:" + clientIp, props.getOtpPerIpPerHour(), Duration.ofHours(1));
                        if (!decision.allowed()) {
                            log.warn("SECURITY_ALERT=RATE_LIMIT_EXCEEDED endpoint={} clientIp={} count={} limit={}",
                                    uri, clientIp, decision.currentCount(), decision.limit());
                            writeError(request, response, ErrorCode.RATE_LIMIT_EXCEEDED, decision.retryAfterSeconds());
                            return;
                        }
                    }
                } else if ("/api/v1/auth/password/reset".equals(uri)
                        || "/api/v1/auth/register/verify".equals(uri)
                        || "/api/v1/auth/register/verify-otp".equals(uri)) {
                    RateLimitStore.RateLimitDecision decision = rateLimitStore.tryConsume(
                            "ip:otpverify:" + clientIp, props.getLoginPerIpPerMinute(), Duration.ofMinutes(1));
                    if (!decision.allowed()) {
                        log.warn("SECURITY_ALERT=RATE_LIMIT_EXCEEDED endpoint={} clientIp={} count={} limit={}",
                                uri, clientIp, decision.currentCount(), decision.limit());
                        writeError(request, response, ErrorCode.RATE_LIMIT_EXCEEDED, decision.retryAfterSeconds());
                        return;
                    }
                }
            }
            chain.doFilter(request, response);
            if (releaseLoginSlotOnSuccess && response.getStatus() == HttpServletResponse.SC_OK) {
                rateLimitStore.release("ip:login:" + clientIp);
            }
        } finally {
            RequestIpHolder.clear();
        }
    }

    static String resolveClientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            int comma = forwarded.indexOf(',');
            String first = (comma >= 0 ? forwarded.substring(0, comma) : forwarded).trim();
            if (!first.isEmpty()) {
                return first;
            }
        }
        String remote = request.getRemoteAddr();
        return (remote != null && !remote.isBlank()) ? remote : "unknown";
    }

    private static void writeError(HttpServletRequest request, HttpServletResponse response, ErrorCode code, long retryAfter)
            throws IOException {
        response.setStatus(code.getHttpStatus().value());
        if (retryAfter > 0) {
            response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(retryAfter));
        }
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        String body = "{\"status\":" + code.getHttpStatus().value()
                + ",\"code\":\"" + code.getCode() + "\""
                + ",\"message\":\"" + escape(code.getDefaultMessage()) + "\""
                + ",\"path\":\"" + escape(request.getRequestURI()) + "\""
                + ",\"timestamp\":\"" + Instant.now() + "\"}";
        response.getWriter().write(body);
    }

    private static String escape(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
