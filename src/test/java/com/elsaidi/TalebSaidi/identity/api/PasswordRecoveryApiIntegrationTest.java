package com.elsaidi.TalebSaidi.identity.api;

import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.identity.application.OtpChallengeService;
import com.elsaidi.TalebSaidi.identity.application.OtpDeliveryService;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.PasswordRecoveryService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.GradeLevel;
import com.elsaidi.TalebSaidi.identity.domain.OtpPurpose;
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

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@EnabledIf("isPostgres18Available")
class PasswordRecoveryApiIntegrationTest {

    private static final String COOKIE = "refresh_token";
    private static Postgres18TestServer postgres;

    @Autowired private WebApplicationContext webApplicationContext;
    @Autowired private UserLifecycleService userLifecycleService;
    @Autowired private PasswordHashService passwordHashService;
    @Autowired private OtpChallengeService otpChallengeService;
    @Autowired private OtpDeliveryService otpDeliveryService;
    @Autowired private PasswordRecoveryService passwordRecoveryService;
    @Autowired private MockLoggingSmsProvider mockLoggingSmsProvider;
    @Autowired private RateLimitStore rateLimitStore;
    @Autowired private AppProperties appProperties;
    @Autowired private JdbcTemplate jdbc;

    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private Instant baseTime;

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
        baseTime = Instant.parse("2026-11-19T20:00:00Z");
        setAllClocks(baseTime);
        appProperties.getSecurity().getDevice().setRevokeDevicesOnPasswordReset(false);
        appProperties.getRateLimit().setCaptchaEnabled(false);
    }

    @AfterEach
    void tearDown() {
        otpChallengeService.setClock(Clock.systemUTC());
        passwordRecoveryService.setClock(Clock.systemUTC());
        rateLimitStore.setClock(Clock.systemUTC());
        rateLimitStore.resetLocalCounters();
        appProperties.getSecurity().getDevice().setRevokeDevicesOnPasswordReset(false);
    }

    private void setAllClocks(Instant instant) {
        Clock fixed = Clock.fixed(instant, ZoneOffset.UTC);
        otpChallengeService.setClock(fixed);
        passwordRecoveryService.setClock(fixed);
        rateLimitStore.setClock(fixed);
    }

    private static String extractCookie(MvcResult result) {
        String header = result.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        assertThat(header).isNotNull();
        String prefix = COOKIE + "=";
        int start = header.indexOf(prefix) + prefix.length();
        return header.substring(start, header.indexOf(';', start));
    }

    private int queryInt(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }

    @Test
    @DisplayName("ID-013: Full password reset via RESET_PASSWORD OTP updates hash, revokes JWT + refresh tokens, clears cookie, and records security notification")
    void fullPasswordRecoveryFlowRevokesAllSessionsAndNotifiesUser() throws Exception {
        String phone = "01012341301";
        String oldPass = "OldSecret#2026";
        String newPass = "BrandNewSecret#2026";

        UserAccountView student = userLifecycleService.createStudentAccount(
                phone, null, passwordHashService.hash(oldPass),
                "طالب استعادة كلمة المرور", GradeLevel.SEC_3, "أسيوط", null, true);

        // 1. Login and establish an active session + bound device
        MvcResult loginResult = mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Forwarded-For", "198.51.100.1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new LoginRequest(phone, oldPass, "student-phone-fp-1301", "Samsung A54"))))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode loginJson = objectMapper.readTree(loginResult.getResponse().getContentAsString());
        String oldJwt = loginJson.at("/data/accessToken/accessToken").asText();
        String oldRefresh = extractCookie(loginResult);

        // Sanity check: active JWT works before reset
        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + oldJwt))
                .andExpect(status().isOk());

        // 2. Request RESET_PASSWORD OTP
        MvcResult forgotResult = mockMvc.perform(post("/api/v1/auth/password/forgot")
                        .header("X-Forwarded-For", "198.51.100.1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ForgotPasswordRequest(phone))))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.data.maskedPhone").value("+2010****1301"))
                .andReturn();

        String otpCode = mockLoggingSmsProvider.getLatestCode(phone).orElseThrow();
        assertThat(forgotResult.getResponse().getContentAsString()).doesNotContain(otpCode);

        // 3. Complete password reset with valid OTP
        MvcResult resetResult = mockMvc.perform(post("/api/v1/auth/password/reset")
                        .header("X-Forwarded-For", "198.51.100.1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ResetPasswordRequest(phone, otpCode, newPass))))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andReturn();

        assertThat(resetResult.getResponse().getHeader(HttpHeaders.SET_COOKIE)).contains("Max-Age=0");

        // 4. Old JWT MUST be rejected immediately (session terminated in DB + Redis)
        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + oldJwt))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SEC-001"));

        // 5. Old Refresh Token MUST be revoked and rejected
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .header("X-Requested-With", "XMLHttpRequest")
                        .cookie(new Cookie(COOKIE, oldRefresh)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SEC-005"));
        assertThat(queryInt("SELECT count(*) FROM refresh_tokens WHERE user_id = ? AND revoked_at IS NULL",
                student.id())).isZero();

        // 6. Security notification MUST be persisted in notifications table (V005)
        assertThat(queryInt("SELECT count(*) FROM notifications WHERE user_id = ? AND type = 'SECURITY_PASSWORD_RESET'",
                student.id())).isEqualTo(1);

        // 7. Old password fails, new password succeeds on the same bound device
        mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Forwarded-For", "198.51.100.1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new LoginRequest(phone, oldPass, "student-phone-fp-1301", "Samsung A54"))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SEC-004"));

        mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Forwarded-For", "198.51.100.1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new LoginRequest(phone, newPass, "student-phone-fp-1301", "Samsung A54"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accessToken.accessToken").isNotEmpty());

        // 8. Replaying the already-consumed OTP MUST fail with 400 SEC-006
        mockMvc.perform(post("/api/v1/auth/password/reset")
                        .header("X-Forwarded-For", "198.51.100.1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new ResetPasswordRequest(phone, otpCode, "AnotherPass#2026"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SEC-006"));
    }

    @Test
    @DisplayName("ID-013: Anti-enumeration on /password/forgot returns identical 200 OK with ZERO SMS for unknown, PENDING, and SUSPENDED accounts")
    void forgotPasswordAntiEnumerationForNonActiveAccounts() throws Exception {
        String pendingPhone = "01112341302";
        String suspendedPhone = "01212341303";
        String unknownPhone = "01512341304";

        userLifecycleService.createStudentAccount(
                pendingPhone, null, passwordHashService.hash("Pending#2026"),
                "طالب معلق", GradeLevel.SEC_1, "قنا", null, false);

        UserAccountView suspended = userLifecycleService.createStudentAccount(
                suspendedPhone, null, passwordHashService.hash("Suspended#2026"),
                "طالب موقوف", GradeLevel.SEC_2, "سوهاج", null, true);
        userLifecycleService.suspendAccount(suspended.id());

        for (String p : List.of(pendingPhone, suspendedPhone, unknownPhone)) {
            mockMvc.perform(post("/api/v1/auth/password/forgot")
                            .header("X-Forwarded-For", "198.51.100.20")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new ForgotPasswordRequest(p))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.success").value(true))
                    .andExpect(jsonPath("$.data.resendCooldownSeconds").value(60));
            assertThat(mockLoggingSmsProvider.getDispatchCount(p)).isZero();
        }
    }

    @Test
    @DisplayName("ID-013: Rejects expired OTP, cross-purpose REGISTER OTP, and locks out after 5 wrong attempts without changing password")
    void rejectsExpiredCrossPurposeAndBruteForcedOtps() throws Exception {
        String phone = "01012341305";
        String originalPass = "KeepThisPass#2026";
        userLifecycleService.createStudentAccount(
                phone, null, passwordHashService.hash(originalPass),
                "طالب اختبار الحالات السلبية", GradeLevel.SEC_2, "الأقصر", null, true);

        // Case A: Cross-purpose OTP (REGISTER code cannot reset password)
        otpDeliveryService.requestOtp(phone, OtpPurpose.REGISTER);
        String registerCode = mockLoggingSmsProvider.getLatestCode(phone).orElseThrow();
        mockMvc.perform(post("/api/v1/auth/password/reset")
                        .header("X-Forwarded-For", "198.51.100.30")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new ResetPasswordRequest(phone, registerCode, "HackedPass#2026"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SEC-006"));

        // Case B: Expired RESET_PASSWORD OTP (> 5 minutes)
        mockMvc.perform(post("/api/v1/auth/password/forgot")
                        .header("X-Forwarded-For", "198.51.100.31")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ForgotPasswordRequest(phone))))
                .andExpect(status().isOk());
        String expiredOtp = mockLoggingSmsProvider.getLatestCode(phone).orElseThrow();

        setAllClocks(baseTime.plus(Duration.ofMinutes(6)));
        mockMvc.perform(post("/api/v1/auth/password/reset")
                        .header("X-Forwarded-For", "198.51.100.31")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new ResetPasswordRequest(phone, expiredOtp, "TooLatePass#2026"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SEC-006"));

        // Case C: 5 wrong attempts lock out the active RESET_PASSWORD challenge (429 SEC-007)
        mockMvc.perform(post("/api/v1/auth/password/forgot")
                        .header("X-Forwarded-For", "198.51.100.32")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ForgotPasswordRequest(phone))))
                .andExpect(status().isOk());
        String freshOtp = mockLoggingSmsProvider.getLatestCode(phone).orElseThrow();
        String wrongOtp = freshOtp.equals("000000") ? "999999" : "000000";

        for (int attempt = 1; attempt <= 4; attempt++) {
            mockMvc.perform(post("/api/v1/auth/password/reset")
                            .header("X-Forwarded-For", "198.51.100.32")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    new ResetPasswordRequest(phone, wrongOtp, "BrutePass#2026"))))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("SEC-006"));
        }
        // 5th wrong attempt triggers exhaustion lockout (429 SEC-007)
        mockMvc.perform(post("/api/v1/auth/password/reset")
                        .header("X-Forwarded-For", "198.51.100.32")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new ResetPasswordRequest(phone, wrongOtp, "BrutePass#2026"))))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("SEC-007"));

        // Even the real code is now blocked because the challenge is exhausted
        mockMvc.perform(post("/api/v1/auth/password/reset")
                        .header("X-Forwarded-For", "198.51.100.32")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new ResetPasswordRequest(phone, freshOtp, "BrutePass#2026"))))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("SEC-007"));

        // Original password still works
        mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Forwarded-For", "198.51.100.33")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(phone, originalPass))))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("ID-013: Optional device revocation policy revokes registered devices on password reset when enabled, and resets login lockout")
    void policyDrivenDeviceRevocationAndLockoutClearing() throws Exception {
        String phone = "01112341306";
        String initialPass = "LockoutPass#2026";
        String resetPass = "UnlockedPass#2026";

        UserAccountView student = userLifecycleService.createStudentAccount(
                phone, null, passwordHashService.hash(initialPass),
                "طالب قفل الحساب", GradeLevel.SEC_3, "أسوان", null, true);

        // Bind a device via login
        mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Forwarded-For", "198.51.100.40")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new LoginRequest(phone, initialPass, "fp-lockout-1306", "iPhone 15"))))
                .andExpect(status().isOk());

        // Trigger 5 failed logins -> account is locked for 15 minutes
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(post("/api/v1/auth/login")
                            .header("X-Forwarded-For", "198.51.100.40")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    new LoginRequest(phone, "WrongPass#" + i, "fp-lockout-1306", "iPhone 15"))))
                    .andExpect(status().isUnauthorized());
        }
        // Confirm locked even with right password
        mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Forwarded-For", "198.51.100.40")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new LoginRequest(phone, initialPass, "fp-lockout-1306", "iPhone 15"))))
                .andExpect(status().isUnauthorized());

        // Enable revoke-devices-on-password-reset policy and complete OTP reset
        appProperties.getSecurity().getDevice().setRevokeDevicesOnPasswordReset(true);

        mockMvc.perform(post("/api/v1/auth/password/forgot")
                        .header("X-Forwarded-For", "198.51.100.41")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ForgotPasswordRequest(phone))))
                .andExpect(status().isOk());
        String otp = mockLoggingSmsProvider.getLatestCode(phone).orElseThrow();

        mockMvc.perform(post("/api/v1/auth/password/reset")
                        .header("X-Forwarded-For", "198.51.100.41")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ResetPasswordRequest(phone, otp, resetPass))))
                .andExpect(status().isOk());

        // Bound device MUST be revoked under policy
        assertThat(queryInt("SELECT count(*) FROM devices WHERE user_id = ? AND status = 'ACTIVE'",
                student.id())).isZero();

        // Verified owner can now log in immediately with new password (lockout cleared) and bind a new device
        mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Forwarded-For", "198.51.100.42")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new LoginRequest(phone, resetPass, "fp-new-device-1306", "Pixel 9"))))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("ID-013: Concurrency - 8 parallel reset requests with the same valid OTP yield exactly 1 winner")
    void concurrentPasswordResetRaceHasSingleWinner() throws Exception {
        String phone = "01512341307";
        userLifecycleService.createStudentAccount(
                phone, null, passwordHashService.hash("RaceInit#2026"),
                "طالب سباق التزامن", GradeLevel.SEC_1, "المنيا", null, true);

        mockMvc.perform(post("/api/v1/auth/password/forgot")
                        .header("X-Forwarded-For", "198.51.100.50")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ForgotPasswordRequest(phone))))
                .andExpect(status().isOk());
        String otp = mockLoggingSmsProvider.getLatestCode(phone).orElseThrow();

        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        AtomicInteger succeeded = new AtomicInteger();
        AtomicInteger rejected = new AtomicInteger();
        List<Future<?>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            final int idx = i;
            futures.add(pool.submit(() -> {
                ready.countDown();
                try {
                    go.await();
                    int status = mockMvc.perform(post("/api/v1/auth/password/reset")
                                    .header("X-Forwarded-For", "198.51.100." + (60 + idx))
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(objectMapper.writeValueAsString(
                                            new ResetPasswordRequest(phone, otp, "RaceWinner#" + idx + "_2026"))))
                            .andReturn()
                            .getResponse()
                            .getStatus();
                    if (status == 200) succeeded.incrementAndGet();
                    else if (status == 400) rejected.incrementAndGet();
                } catch (Exception ex) {
                    throw new IllegalStateException(ex);
                }
            }));
        }

        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        go.countDown();
        for (Future<?> f : futures) {
            f.get(30, TimeUnit.SECONDS);
        }
        pool.shutdownNow();

        assertThat(succeeded.get()).isEqualTo(1);
        assertThat(rejected.get()).isEqualTo(threads - 1);
    }
}
