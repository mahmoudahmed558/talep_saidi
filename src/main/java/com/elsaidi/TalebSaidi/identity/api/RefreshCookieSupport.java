package com.elsaidi.TalebSaidi.identity.api;

import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.time.Duration;

/**
 * Builds/reads the refresh-token cookie ({@code HttpOnly; Secure; SameSite=Strict}, scoped to the auth path)
 * and enforces the CSRF guard for cookie-authenticated endpoints (ID-009).
 * <p>
 * CSRF defence for refresh/logout-by-cookie: SameSite=Strict, a mandatory non-simple header
 * ({@code X-Requested-With}, which forces a CORS preflight for cross-site callers) and an Origin allow-list check.
 */
@Component
@RequiredArgsConstructor
public class RefreshCookieSupport {

    static final String CSRF_HEADER = "X-Requested-With";

    private final AppProperties appProperties;

    public String build(String rawToken) {
        AppProperties.RefreshCookieProperties c = appProperties.getSecurity().getJwt().getRefreshCookie();
        long days = Math.max(1, appProperties.getSecurity().getJwt().getRefreshTokenExpirationDays());
        return ResponseCookie.from(c.getName(), rawToken)
                .httpOnly(true)
                .secure(c.isSecure())
                .sameSite(c.getSameSite())
                .path(c.getPath())
                .maxAge(Duration.ofDays(days))
                .build()
                .toString();
    }

    public String clear() {
        AppProperties.RefreshCookieProperties c = appProperties.getSecurity().getJwt().getRefreshCookie();
        return ResponseCookie.from(c.getName(), "")
                .httpOnly(true)
                .secure(c.isSecure())
                .sameSite(c.getSameSite())
                .path(c.getPath())
                .maxAge(Duration.ZERO)
                .build()
                .toString();
    }

    public String extract(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        String name = appProperties.getSecurity().getJwt().getRefreshCookie().getName();
        for (Cookie cookie : cookies) {
            if (name.equals(cookie.getName()) && cookie.getValue() != null && !cookie.getValue().isBlank()) {
                return cookie.getValue();
            }
        }
        return null;
    }

    public void assertCsrfSafe(HttpServletRequest request) {
        String guard = request.getHeader(CSRF_HEADER);
        if (guard == null || guard.isBlank()) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED, "Missing anti-CSRF request header");
        }
        String origin = request.getHeader("Origin");
        if (origin != null) {
            if (!appProperties.getCors().getAllowedOrigins().contains(origin)) {
                throw new BusinessException(ErrorCode.ACCESS_DENIED, "Origin is not allowed");
            }
            return;
        }
        String referer = request.getHeader("Referer");
        if (referer != null && !referer.isBlank()) {
            String refererOrigin = extractOrigin(referer);
            if (refererOrigin == null || !appProperties.getCors().getAllowedOrigins().contains(refererOrigin)) {
                throw new BusinessException(ErrorCode.ACCESS_DENIED, "Referer origin is not allowed");
            }
        }
    }

    private static String extractOrigin(String url) {
        try {
            URI uri = URI.create(url.trim());
            if (uri.getScheme() == null || uri.getHost() == null) {
                return null;
            }
            return uri.getPort() > 0
                    ? uri.getScheme() + "://" + uri.getHost() + ":" + uri.getPort()
                    : uri.getScheme() + "://" + uri.getHost();
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }
}
