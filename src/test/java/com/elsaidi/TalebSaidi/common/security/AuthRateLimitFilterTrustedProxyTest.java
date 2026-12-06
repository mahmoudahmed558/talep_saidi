package com.elsaidi.TalebSaidi.common.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("PROD-CFG-01: AuthRateLimitFilter Trusted Proxy & X-Forwarded-For Anti-Spoofing Tests")
class AuthRateLimitFilterTrustedProxyTest {

    private static final List<String> DOCKER_AND_LOOPBACK_PROXIES = List.of(
            "127.0.0.1/32",
            "::1/128",
            "10.0.0.0/8",
            "172.16.0.0/12",
            "192.168.0.0/16"
    );

    @Test
    @DisplayName("Negative: Untrusted public client cannot spoof IP via X-Forwarded-For or X-Real-IP")
    void untrustedClientCannotSpoofForwardedHeaders() {
        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        req.setRemoteAddr("203.0.113.55");
        req.addHeader("X-Forwarded-For", "1.2.3.4");
        req.addHeader("X-Real-IP", "5.6.7.8");

        String resolved = AuthRateLimitFilter.resolveClientIp(req, DOCKER_AND_LOOPBACK_PROXIES);
        assertThat(resolved).isEqualTo("203.0.113.55");
    }

    @Test
    @DisplayName("Negative: Forged leftmost XFF hop prepended before trusted proxy is ignored (right-to-left walk)")
    void forgedLeftmostXffHopIsIgnoredWhenBehindTrustedProxy() {
        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        req.setRemoteAddr("172.18.0.4"); // Docker internal_net Nginx proxy
        req.addHeader("X-Forwarded-For", "1.1.1.1, 198.51.100.88");

        String resolved = AuthRateLimitFilter.resolveClientIp(req, DOCKER_AND_LOOPBACK_PROXIES);
        assertThat(resolved).isEqualTo("198.51.100.88");
    }

    @Test
    @DisplayName("Positive: Trusted Docker Nginx proxy forwarding verified student IP resolves distinct real student IPs")
    void trustedProxyForwardsDistinctStudentIps() {
        MockHttpServletRequest student1 = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        student1.setRemoteAddr("172.18.0.4");
        student1.addHeader("X-Real-IP", "41.234.10.11");
        student1.addHeader("X-Forwarded-For", "41.234.10.11");

        MockHttpServletRequest student2 = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        student2.setRemoteAddr("172.18.0.4");
        student2.addHeader("X-Real-IP", "41.234.10.12");
        student2.addHeader("X-Forwarded-For", "41.234.10.12");

        assertThat(AuthRateLimitFilter.resolveClientIp(student1, DOCKER_AND_LOOPBACK_PROXIES))
                .isEqualTo("41.234.10.11");
        assertThat(AuthRateLimitFilter.resolveClientIp(student2, DOCKER_AND_LOOPBACK_PROXIES))
                .isEqualTo("41.234.10.12");
    }

    @Test
    @DisplayName("Positive: Trusted proxy chain skips intermediate private hops and returns true IPv4/IPv6 client")
    void trustedProxyChainSkipsInternalHops() {
        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        req.setRemoteAddr("10.0.1.5");
        req.addHeader("X-Forwarded-For", "41.234.99.21, 172.18.0.2");

        assertThat(AuthRateLimitFilter.resolveClientIp(req, DOCKER_AND_LOOPBACK_PROXIES))
                .isEqualTo("41.234.99.21");

        MockHttpServletRequest ipv6Req = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        ipv6Req.setRemoteAddr("::1");
        ipv6Req.addHeader("X-Forwarded-For", "2c0f:fc88:12::42");

        assertThat(AuthRateLimitFilter.resolveClientIp(ipv6Req, DOCKER_AND_LOOPBACK_PROXIES))
                .isEqualTo("2c0f:fc88:12::42");
    }

    @Test
    @DisplayName("Negative: Malformed or hostname-like XFF header does not trigger DNS lookup and falls back safely")
    void malformedXffFallsBackSafelyWithoutDnsLookup() {
        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        req.setRemoteAddr("172.18.0.4");
        req.addHeader("X-Forwarded-For", "evil.example.com, not-an-ip");

        assertThat(AuthRateLimitFilter.resolveClientIp(req, DOCKER_AND_LOOPBACK_PROXIES))
                .isEqualTo("172.18.0.4");
    }
}
