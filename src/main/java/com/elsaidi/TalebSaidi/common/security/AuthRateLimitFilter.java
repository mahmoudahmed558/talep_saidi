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
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * HTTP filter resolving the caller's client IP into {@link RequestIpHolder} and enforcing
 * per-IP rate limiting + optional CAPTCHA verification on public authentication endpoints (ID-012).
 */
@Slf4j
public class AuthRateLimitFilter extends OncePerRequestFilter {

    private static final Pattern IPV4_LITERAL = Pattern.compile("^\\d{1,3}(\\.\\d{1,3}){3}$");
    private static final Pattern IPV6_LITERAL = Pattern.compile("^[0-9a-fA-F:]+$");
    private static final List<String> DEFAULT_TRUSTED_PROXIES = List.of(
            "127.0.0.1/32",
            "::1/128",
            "10.0.0.0/8",
            "172.16.0.0/12",
            "192.168.0.0/16"
    );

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
        AppProperties.RateLimitProperties props = appProperties.getRateLimit();
        String clientIp = resolveClientIp(request, props.getTrustedProxies());
        RequestIpHolder.set(clientIp);
        boolean releaseLoginSlotOnSuccess = false;
        try {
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
        return resolveClientIp(request, DEFAULT_TRUSTED_PROXIES);
    }

    /**
     * Resolves the caller's client IP safely against {@code X-Forwarded-For} spoofing (PROD-CFG-01):
     * <ul>
     *   <li>If {@code request.getRemoteAddr()} is NOT inside {@code trustedProxyCidrs}, all forwarded
     *       headers ({@code X-Forwarded-For}, {@code X-Real-IP}) are ignored and {@code remoteAddr} is returned.</li>
     *   <li>If {@code request.getRemoteAddr()} IS a trusted reverse proxy (e.g. Nginx on Docker internal_net),
     *       {@code X-Forwarded-For} is walked right-to-left to select the rightmost non-proxy client IP,
     *       preventing attackers from prepending forged IPs on the left.</li>
     * </ul>
     */
    static String resolveClientIp(HttpServletRequest request, List<String> trustedProxyCidrs) {
        String remote = normalizeIp(request.getRemoteAddr());
        if (remote == null) {
            return "unknown";
        }
        List<String> trusted = (trustedProxyCidrs != null && !trustedProxyCidrs.isEmpty())
                ? trustedProxyCidrs
                : DEFAULT_TRUSTED_PROXIES;

        if (!isTrustedProxy(remote, trusted)) {
            return remote;
        }

        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            String[] hops = forwarded.split(",");
            String fallbackValid = null;
            for (int i = hops.length - 1; i >= 0; i--) {
                String candidate = normalizeIp(hops[i]);
                if (candidate == null) {
                    continue;
                }
                fallbackValid = candidate;
                if (!isTrustedProxy(candidate, trusted)) {
                    return candidate;
                }
            }
            if (fallbackValid != null) {
                return fallbackValid;
            }
        }

        String realIp = normalizeIp(request.getHeader("X-Real-IP"));
        if (realIp != null) {
            return realIp;
        }
        return remote;
    }

    static boolean isTrustedProxy(String ip, List<String> cidrs) {
        if (ip == null || cidrs == null || cidrs.isEmpty()) {
            return false;
        }
        byte[] ipBytes = parseIpLiteral(ip);
        if (ipBytes == null) {
            return false;
        }
        for (String rawCidr : cidrs) {
            if (rawCidr != null && matchesCidr(ipBytes, rawCidr.trim())) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchesCidr(byte[] ipBytes, String cidr) {
        if (cidr.isEmpty()) {
            return false;
        }
        int slash = cidr.indexOf('/');
        String networkPart = slash >= 0 ? cidr.substring(0, slash).trim() : cidr;
        byte[] netBytes = parseIpLiteral(networkPart);
        if (netBytes == null || netBytes.length != ipBytes.length) {
            return false;
        }
        int maxBits = netBytes.length * 8;
        int prefixLen = maxBits;
        if (slash >= 0) {
            try {
                prefixLen = Integer.parseInt(cidr.substring(slash + 1).trim());
            } catch (NumberFormatException ex) {
                return false;
            }
        }
        if (prefixLen < 0 || prefixLen > maxBits) {
            return false;
        }
        int fullBytes = prefixLen / 8;
        for (int i = 0; i < fullBytes; i++) {
            if (ipBytes[i] != netBytes[i]) {
                return false;
            }
        }
        int remBits = prefixLen % 8;
        if (remBits > 0) {
            int mask = 0xFF << (8 - remBits);
            return (ipBytes[fullBytes] & mask) == (netBytes[fullBytes] & mask);
        }
        return true;
    }

    private static String normalizeIp(String raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.trim();
        if (s.isEmpty()) {
            return null;
        }
        // Strip IPv6 brackets if present
        if (s.startsWith("[") && s.endsWith("]")) {
            s = s.substring(1, s.length() - 1).trim();
        }
        return parseIpLiteral(s) != null ? s : null;
    }

    private static byte[] parseIpLiteral(String ip) {
        if (ip == null || ip.isEmpty()) {
            return null;
        }
        boolean looksIpv4 = IPV4_LITERAL.matcher(ip).matches();
        boolean looksIpv6 = !looksIpv4 && ip.contains(":") && IPV6_LITERAL.matcher(ip).matches();
        if (!looksIpv4 && !looksIpv6) {
            return null;
        }
        try {
            return InetAddress.getByName(ip).getAddress();
        } catch (Exception ex) {
            return null;
        }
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
