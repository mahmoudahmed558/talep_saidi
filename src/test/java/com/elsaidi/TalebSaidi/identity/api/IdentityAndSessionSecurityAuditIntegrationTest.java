package com.elsaidi.TalebSaidi.identity.api;

import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.identity.application.JwtTokenService;
import com.elsaidi.TalebSaidi.identity.application.OtpChallengeService;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.GradeLevel;
import com.elsaidi.TalebSaidi.identity.domain.OtpPurpose;
import com.elsaidi.TalebSaidi.identity.domain.User;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.identity.infrastructure.UserRepository;
import com.elsaidi.TalebSaidi.identity.infrastructure.sms.MockLoggingSmsProvider;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end Phase 04 Identity & Session Security Audit Suite (ID-014).
 * Validates all 6 mandatory security domains before moving to Phase 05:
 * <ol>
 *     <li>Brute force & rate-limiting controls</li>
 *     <li>Token theft, replay, algorithm tampering & suspension revocation</li>
 *     <li>Vertical & horizontal privilege escalation (including Actuator hardening)</li>
 *     <li>Session fixation prevention</li>
 *     <li>Cookie security flags, Cache-Control, security headers & Origin/Referer CSRF defense</li>
 *     <li>Secret & PII leakage audit across HTTP responses, JWT claims, DTO toString(), and DB storage</li>
 * </ol>
 */
@SpringBootTest
@EnabledIf("isPostgres18Available")
class IdentityAndSessionSecurityAuditIntegrationTest {

    private static final String COOKIE = "refresh_token";
    private static final Base64.Encoder B64_URL = Base64.getUrlEncoder().withoutPadding();
    private static Postgres18TestServer postgres;

    @Autowired private WebApplicationContext webApplicationContext;
    @Autowired private UserLifecycleService userLifecycleService;
    @Autowired private UserRepository userRepository;
    @Autowired private PasswordHashService passwordHashService;
    @Autowired private JwtTokenService jwtTokenService;
    @Autowired private OtpChallengeService otpChallengeService;
    @Autowired private MockLoggingSmsProvider mockLoggingSmsProvider;
    @Autowired private RateLimitStore rateLimitStore;
    @Autowired private AppProperties appProperties;
    @Autowired private JdbcTemplate jdbc;

    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper();

    static boolean isPostgres18Available() {
        return Postgres18TestServer.isAvailable();
    }

    @BeforeAll
    static void startPostgres() {
        postgres = Postgres18TestServer.start();
    }

    @AfterAll
    static void stopPostgres() {
        if (postgres != null) {
            postgres.close();
        }
    }

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        if (postgres != null) {
            registry.add("spring.datasource.url", postgres::getJdbcUrl);
            registry.add("spring.datasource.username", postgres::getUsername);
            registry.add("spring.datasource.password", postgres::getPassword);
        }
    }

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
        rateLimitStore.setRedisTemplate(null);
        rateLimitStore.resetLocalCounters();
        mockLoggingSmsProvider.clear();
        appProperties.getRateLimit().setEnabled(true);
        appProperties.getRateLimit().setLoginPerIpPerMinute(30);
        appProperties.getRateLimit().setOtpPerIpPerHour(15);
        appProperties.getRateLimit().setCaptchaEnabled(false);
    }

    @AfterEach
    void tearDown() {
        rateLimitStore.resetLocalCounters();
        appProperties.getRateLimit().setLoginPerIpPerMinute(30);
        appProperties.getRateLimit().setOtpPerIpPerHour(15);
    }

    private record AuthBundle(UUID userId, String sessionId, String accessToken, String refreshCookie, MvcResult rawResult) {
    }

    private AuthBundle createAndLoginStudent(String phone, String pass, String fp) throws Exception {
        UserAccountView u = userLifecycleService.createStudentAccount(
                phone, null, passwordHashService.hash(pass),
                "طالب تدقيق أمني", GradeLevel.SEC_3, "أسيوط", null, true);
        return login(u.id(), phone, pass, fp, "198.51.100.101");
    }

    private AuthBundle createAndLoginRole(String phone, String pass, UserRole role) throws Exception {
        User created = userRepository.saveAndFlush(
                User.createActive(phone, null, passwordHashService.hash(pass), "حساب " + role, role, Instant.now()));
        return login(created.getId(), phone, pass, "fp-" + role.name(), "198.51.100.102");
    }

    private AuthBundle login(UUID userId, String phone, String pass, String fp, String ip) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(phone, pass, fp, "AuditDevice"))))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
        String jwt = json.at("/data/accessToken/accessToken").asText();
        String sid = json.at("/data/sessionId").asText();
        String setCookie = result.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        String prefix = COOKIE + "=";
        int start = setCookie.indexOf(prefix) + prefix.length();
        String refresh = setCookie.substring(start, setCookie.indexOf(';', start));
        return new AuthBundle(userId, sid, jwt, refresh, result);
    }

    @Test
    @DisplayName("ID-014 [1/6]: Brute force defense on /password/reset and /password/forgot blocks IP floods with 429 SEC-010 and Retry-After")
    void bruteForceDefenseOnPasswordRecoveryEndpoints() throws Exception {
        appProperties.getRateLimit().setLoginPerIpPerMinute(3);
        appProperties.getRateLimit().setOtpPerIpPerHour(2);

        String resetPayload = objectMapper.writeValueAsString(
                new ResetPasswordRequest("01012341401", "123456", "SomePass#2026"));

        for (int i = 0; i < 3; i++) {
            mockMvc.perform(post("/api/v1/auth/password/reset")
                            .header("X-Forwarded-For", "203.0.113.200")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(resetPayload))
                    .andExpect(status().isBadRequest());
        }
        // 4th attempt from same IP -> 429 SEC-010 + Retry-After
        mockMvc.perform(post("/api/v1/auth/password/reset")
                        .header("X-Forwarded-For", "203.0.113.200")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(resetPayload))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("SEC-010"))
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER));

        // Forgot password IP flood probing unknown phones also throttled
        String forgotPayload = objectMapper.writeValueAsString(new ForgotPasswordRequest("01012341499"));
        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post("/api/v1/auth/password/forgot")
                            .header("X-Forwarded-For", "203.0.113.201")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(forgotPayload))
                    .andExpect(status().isOk());
        }
        mockMvc.perform(post("/api/v1/auth/password/forgot")
                        .header("X-Forwarded-For", "203.0.113.201")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(forgotPayload))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("SEC-010"))
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER));
    }

    @Test
    @DisplayName("ID-014 [2/6]: Token tampering (alg=none, alg confusion, escalated role claim, forged sub) and suspension/deletion revoke BOTH JWT and refresh tokens")
    void tokenTamperingAndAccountSuspensionRevokeEverything() throws Exception {
        AuthBundle student = createAndLoginStudent("01012341402", "AuditPass#2026", "fp-audit-1402");
        String[] parts = student.accessToken().split("\\.");
        assertThat(parts).hasSize(3);

        // 1. alg=none attack
        String algNoneHeader = B64_URL.encodeToString("{\"alg\":\"none\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
        String algNoneToken = algNoneHeader + "." + parts[1] + ".";
        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + algNoneToken))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SEC-001"));

        // 2. Algorithm confusion header (HS384)
        String hs384Header = B64_URL.encodeToString("{\"alg\":\"HS384\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + hs384Header + "." + parts[1] + "." + parts[2]))
                .andExpect(status().isUnauthorized());

        // 3. Payload tampering: elevate role to SUPER_ADMIN while keeping signature
        String decodedPayload = new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8);
        String escalatedPayload = B64_URL.encodeToString(
                decodedPayload.replace("\"STUDENT\"", "\"SUPER_ADMIN\"").getBytes(StandardCharsets.UTF_8));
        mockMvc.perform(post("/api/v1/admin/users/" + student.userId() + "/suspend")
                        .header("Authorization", "Bearer " + parts[0] + "." + escalatedPayload + "." + parts[2]))
                .andExpect(status().isUnauthorized());

        // 4. Oversized token (> 2048 chars)
        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + "A".repeat(2500)))
                .andExpect(status().isUnauthorized());

        // 5. Account suspension revokes BOTH live JWT and active refresh tokens (even if later reactivated!)
        userLifecycleService.suspendAccount(student.userId());

        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + student.accessToken()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .header("X-Requested-With", "XMLHttpRequest")
                        .cookie(new Cookie(COOKIE, student.refreshCookie())))
                .andExpect(status().isUnauthorized());

        // Even after reactivation, the pre-suspension refresh token MUST stay dead!
        userLifecycleService.reactivateAccount(student.userId());
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .header("X-Requested-With", "XMLHttpRequest")
                        .cookie(new Cookie(COOKIE, student.refreshCookie())))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("ID-014 [3/6]: Privilege escalation (horizontal + vertical) & Actuator hardening (only /actuator/health is public; /actuator/metrics requires SUPER_ADMIN)")
    void privilegeEscalationAndActuatorHardening() throws Exception {
        AuthBundle studentA = createAndLoginStudent("01112341403", "PrivPass#2026", "fp-audit-1403");
        AuthBundle studentB = createAndLoginStudent("01112341404", "PrivPass#2026", "fp-audit-1404");
        AuthBundle support = createAndLoginRole("01212341405", "SuppPass#2026", UserRole.SUPPORT);
        AuthBundle superAdmin = createAndLoginRole("01512341406", "AdminPass#2026", UserRole.SUPER_ADMIN);

        // Horizontal: Student A cannot reset Student B's devices or suspend Student B
        mockMvc.perform(post("/api/v1/auth/users/" + studentB.userId() + "/devices/reset")
                        .header("Authorization", "Bearer " + studentA.accessToken()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SEC-002"));

        mockMvc.perform(post("/api/v1/support/users/" + studentB.userId() + "/devices/reset")
                        .header("Authorization", "Bearer " + studentA.accessToken()))
                .andExpect(status().isForbidden());

        // Vertical: SUPPORT cannot access /api/v1/admin/**
        mockMvc.perform(post("/api/v1/admin/users/" + studentB.userId() + "/suspend")
                        .header("Authorization", "Bearer " + support.accessToken()))
                .andExpect(status().isForbidden());

        // Actuator hardening: /actuator/health/liveness is public (200), /actuator/health hides internal details when unauthenticated,
        // and /actuator/metrics is strictly restricted to SUPER_ADMIN
        mockMvc.perform(get("/actuator/health/liveness"))
                .andExpect(status().isOk());

        MvcResult publicHealth = mockMvc.perform(get("/actuator/health")).andReturn();
        assertThat(publicHealth.getResponse().getStatus()).isIn(200, 503);
        assertThat(publicHealth.getResponse().getContentAsString())
                .doesNotContain("PostgreSQL")
                .doesNotContain("components");

        mockMvc.perform(get("/actuator/metrics"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/actuator/metrics").header("Authorization", "Bearer " + studentA.accessToken()))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/actuator/metrics").header("Authorization", "Bearer " + support.accessToken()))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/actuator/metrics").header("Authorization", "Bearer " + superAdmin.accessToken()))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("ID-014 [4/6]: Session fixation prevention - login ignores attacker-supplied Bearer token and Refresh cookie and rotates sessionId")
    void sessionFixationPreventionOnLogin() throws Exception {
        String phone = "01012341407";
        String pass = "FixationPass#2026";
        AuthBundle preLogin = createAndLoginStudent(phone, pass, "fp-fixation-1407");

        // Attacker plants stale Authorization header + stale refresh_token cookie on login request
        MvcResult freshLogin = mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Forwarded-For", "198.51.100.110")
                        .header("Authorization", "Bearer " + preLogin.accessToken())
                        .cookie(new Cookie(COOKIE, preLogin.refreshCookie()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new LoginRequest(phone, pass, "fp-fixation-1407", "AuditDevice"))))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode freshJson = objectMapper.readTree(freshLogin.getResponse().getContentAsString());
        String newSessionId = freshJson.at("/data/sessionId").asText();
        String newJwt = freshJson.at("/data/accessToken/accessToken").asText();

        assertThat(newSessionId).isNotEqualTo(preLogin.sessionId());
        assertThat(newJwt).isNotEqualTo(preLogin.accessToken());

        // Pre-login session JWT & refresh cookie are both dead
        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + preLogin.accessToken()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .header("X-Requested-With", "XMLHttpRequest")
                        .cookie(new Cookie(COOKIE, preLogin.refreshCookie())))
                .andExpect(status().isUnauthorized());

        // Fresh session works
        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + newJwt))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("ID-014 [5/6]: Cookie/CSRF & HTTP Security Headers - rejects foreign Origin AND foreign Referer without burning token, sets nosniff/DENY/no-store")
    void cookieCsrfOriginRefererAndSecurityHeaders() throws Exception {
        AuthBundle s = createAndLoginStudent("01212341408", "CsrfAudit#2026", "fp-csrf-1408");

        // Verify security headers on login response
        assertThat(s.rawResult().getResponse().getHeader(HttpHeaders.CACHE_CONTROL)).isEqualTo("no-store");
        assertThat(s.rawResult().getResponse().getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(s.rawResult().getResponse().getHeader("X-Frame-Options")).isEqualTo("DENY");

        // Verify refresh cookie flags
        String setCookie = s.rawResult().getResponse().getHeader(HttpHeaders.SET_COOKIE);
        assertThat(setCookie)
                .contains("HttpOnly")
                .contains("Secure")
                .contains("SameSite=Strict")
                .contains("Path=/api/v1/auth");

        // Reject missing X-Requested-With
        mockMvc.perform(post("/api/v1/auth/refresh").cookie(new Cookie(COOKIE, s.refreshCookie())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SEC-002"));

        // Reject foreign Origin
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .header("X-Requested-With", "XMLHttpRequest")
                        .header("Origin", "https://phishing.attacker.example")
                        .cookie(new Cookie(COOKIE, s.refreshCookie())))
                .andExpect(status().isForbidden());

        // Reject foreign Referer when Origin is absent
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .header("X-Requested-With", "XMLHttpRequest")
                        .header("Referer", "https://phishing.attacker.example/steal?x=1")
                        .cookie(new Cookie(COOKIE, s.refreshCookie())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SEC-002"));

        // Legitimate allow-listed Referer succeeds (proving blocked CSRF attempts did NOT burn the token)
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .header("X-Requested-With", "XMLHttpRequest")
                        .header("Referer", "http://localhost:5173/dashboard")
                        .cookie(new Cookie(COOKIE, s.refreshCookie())))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));
    }

    @Test
    @DisplayName("ID-014 [6/6]: Zero secret/PII leakage across HTTP responses, JWT claims, DTO toString(), and PostgreSQL rows at rest")
    void zeroSecretAndPiiLeakageAudit() throws Exception {
        String phone = "01512341409";
        String secretPassword = "UltraSecretLeakCheck#2026";
        String rawFp = "raw-device-fingerprint-secret-1409";

        // Register student -> inspect response body for secrets
        MvcResult regResult = mockMvc.perform(post("/api/v1/auth/register")
                        .header("X-Forwarded-For", "198.51.100.120")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new StudentRegistrationRequest(
                                phone, "طالب فحص التسريب", secretPassword, GradeLevel.SEC_3, "أسيوط", null, "leak1409@example.com"))))
                .andExpect(status().isCreated())
                .andReturn();
        String regBody = regResult.getResponse().getContentAsString();
        String otpCode = mockLoggingSmsProvider.getLatestCode(phone).orElseThrow();

        assertThat(regBody)
                .doesNotContain(secretPassword)
                .doesNotContain(otpCode)
                .doesNotContain("$2a$")
                .doesNotContain(appProperties.getSecurity().getJwt().getSecret())
                .doesNotContain(appProperties.getOtp().getHmacSecret());

        // Activate & login -> inspect login body & JWT claims
        mockMvc.perform(post("/api/v1/auth/register/verify")
                        .header("X-Forwarded-For", "198.51.100.120")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new VerifyRegistrationOtpRequest(phone, otpCode))))
                .andExpect(status().isOk());

        User user = userRepository.findByPhone("+201512341409").orElseThrow();
        AuthBundle auth = login(user.getId(), phone, secretPassword, rawFp, "198.51.100.120");
        String loginBody = auth.rawResult().getResponse().getContentAsString();

        assertThat(loginBody)
                .doesNotContain(secretPassword)
                .doesNotContain("$2a$")
                .doesNotContain(auth.refreshCookie())
                .doesNotContain(rawFp)
                .doesNotContain(appProperties.getSecurity().getJwt().getSecret());

        // Decode JWT payload -> assert ZERO PII and exact minimal claim set
        String payloadJson = new String(
                Base64.getUrlDecoder().decode(auth.accessToken().split("\\.")[1]), StandardCharsets.UTF_8);
        @SuppressWarnings("unchecked")
        Map<String, Object> claims = objectMapper.readValue(payloadJson, Map.class);
        assertThat(claims.keySet()).containsExactlyInAnyOrder("iss", "aud", "sub", "role", "sid", "iat", "nbf", "exp", "jti");
        assertThat(payloadJson)
                .doesNotContain("1512341409")
                .doesNotContain("leak1409@example.com")
                .doesNotContain("فحص التسريب")
                .doesNotContain(secretPassword);

        // Database at-rest audit: hashes only, zero plaintext secrets
        String storedPasswordHash = jdbc.queryForObject("SELECT password_hash FROM users WHERE id = ?", String.class, user.getId());
        assertThat(storedPasswordHash).startsWith("$2a$12$").hasSize(60).doesNotContain(secretPassword);

        List<String> otpHashes = jdbc.queryForList("SELECT code_hash FROM otp_challenges WHERE phone = ?", String.class, "+201512341409");
        assertThat(otpHashes).isNotEmpty().allSatisfy(h -> assertThat(h).hasSize(64).doesNotContain(otpCode));

        List<String> refreshHashes = jdbc.queryForList("SELECT token_hash FROM refresh_tokens WHERE user_id = ?", String.class, user.getId());
        assertThat(refreshHashes).isNotEmpty().allSatisfy(h -> assertThat(h).hasSize(64).doesNotContain(auth.refreshCookie()));

        List<String> deviceHashes = jdbc.queryForList("SELECT fingerprint_hash FROM devices WHERE user_id = ?", String.class, user.getId());
        assertThat(deviceHashes).isNotEmpty().allSatisfy(h -> assertThat(h).hasSize(64).doesNotContain(rawFp));

        // DTO toString() redaction audit
        assertThat(new LoginRequest(phone, secretPassword, rawFp, "Phone").toString())
                .doesNotContain(secretPassword).doesNotContain(rawFp).doesNotContain("1512341409");
        assertThat(new ResetPasswordRequest(phone, otpCode, secretPassword).toString())
                .doesNotContain(secretPassword).doesNotContain(otpCode).doesNotContain("1512341409");
        assertThat(new ForgotPasswordRequest(phone).toString())
                .doesNotContain("1512341409");
        assertThat(new ChangePasswordRequest(secretPassword, "NewPass#999").toString())
                .doesNotContain(secretPassword).doesNotContain("NewPass#999");
        assertThat(new VerifyRegistrationOtpRequest(phone, otpCode).toString())
                .doesNotContain(otpCode).doesNotContain("1512341409");
    }
}
