package com.elsaidi.TalebSaidi.identity.api;

import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.common.security.CaptchaVerifier;
import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.identity.application.OtpChallengeService;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.GradeLevel;
import com.elsaidi.TalebSaidi.identity.infrastructure.sms.MockLoggingSmsProvider;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@EnabledIf("isPostgres18Available")
class RateLimitingAndOtpAbuseIntegrationTest {

    private static Postgres18TestServer postgres;

    @Autowired private WebApplicationContext webApplicationContext;
    @Autowired private RateLimitStore rateLimitStore;
    @Autowired private AppProperties appProperties;
    @Autowired private OtpChallengeService otpChallengeService;
    @Autowired private MockLoggingSmsProvider mockLoggingSmsProvider;
    @Autowired private UserLifecycleService userLifecycleService;
    @Autowired private PasswordHashService passwordHashService;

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
        // Force deterministic in-memory buckets with zero Redis dependency for rate-limit assertions
        rateLimitStore.setRedisTemplate(null);
        rateLimitStore.resetLocalCounters();
        mockLoggingSmsProvider.clear();
        baseTime = Instant.parse("2026-11-19T19:00:00Z");
        otpChallengeService.setClock(Clock.fixed(baseTime, ZoneOffset.UTC));
        rateLimitStore.setClock(Clock.fixed(baseTime, ZoneOffset.UTC));
        restoreDefaultRateLimits();
    }

    @AfterEach
    void tearDown() {
        restoreDefaultRateLimits();
        rateLimitStore.resetLocalCounters();
        otpChallengeService.setClock(Clock.systemUTC());
        rateLimitStore.setClock(Clock.systemUTC());
    }

    private void restoreDefaultRateLimits() {
        AppProperties.RateLimitProperties rl = appProperties.getRateLimit();
        rl.setEnabled(true);
        rl.setOtpPerPhonePerHour(3);
        rl.setOtpPerIpPerHour(15);
        rl.setOtpGlobalDailyCap(5000);
        rl.setOtpCircuitBreakerOpen(false);
        rl.setLoginPerIpPerMinute(30);
        rl.setRegisterPerIpPerHour(20);
        rl.setCaptchaEnabled(false);
    }

    private void advanceClock(Duration duration) {
        baseTime = baseTime.plus(duration);
        otpChallengeService.setClock(Clock.fixed(baseTime, ZoneOffset.UTC));
        rateLimitStore.setClock(Clock.fixed(baseTime, ZoneOffset.UTC));
    }

    @Test
    @DisplayName("ID-012: Enforces 3/hour/number OTP limit with 429 SEC-007 and guarantees 4th request sends ZERO SMS")
    void enforcesPerPhoneHourlyOtpLimitAndBlocksSmsDispatch() throws Exception {
        String phone = "01012340901";
        StudentRegistrationRequest registerReq = new StudentRegistrationRequest(
                phone, "طالب اختبار الحد الساعي", "AbusePass#2026", GradeLevel.SEC_3, "أسيوط", null, null);

        // OTP #1 via registration
        mockMvc.perform(post("/api/v1/auth/register")
                        .header("X-Forwarded-For", "198.51.100.10")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(registerReq)))
                .andExpect(status().isCreated());
        assertThat(mockLoggingSmsProvider.getDispatchCount(phone)).isEqualTo(1);

        // OTP #2 after 61s cooldown
        advanceClock(Duration.ofSeconds(61));
        mockMvc.perform(post("/api/v1/auth/register/resend-otp")
                        .header("X-Forwarded-For", "198.51.100.10")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ResendRegistrationOtpRequest(phone))))
                .andExpect(status().isOk());
        assertThat(mockLoggingSmsProvider.getDispatchCount(phone)).isEqualTo(2);

        // OTP #3 after 61s cooldown
        advanceClock(Duration.ofSeconds(61));
        mockMvc.perform(post("/api/v1/auth/register/resend-otp")
                        .header("X-Forwarded-For", "198.51.100.10")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ResendRegistrationOtpRequest(phone))))
                .andExpect(status().isOk());
        assertThat(mockLoggingSmsProvider.getDispatchCount(phone)).isEqualTo(3);

        // OTP #4 (past 60s cooldown, still inside 1 hour window!) -> 429 SEC-007 and NO SMS SENT!
        advanceClock(Duration.ofSeconds(61));
        mockMvc.perform(post("/api/v1/auth/register/resend-otp")
                        .header("X-Forwarded-For", "198.51.100.10")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ResendRegistrationOtpRequest(phone))))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("SEC-007"));

        // CRITICAL DoD verification: SMS dispatch count MUST remain 3 (zero SMS sent on 429!)
        assertThat(mockLoggingSmsProvider.getDispatchCount(phone)).isEqualTo(3);
    }

    @Test
    @DisplayName("ID-012: Enforces per-IP login rate limit with 429 SEC-010 and Retry-After header without impacting other IPs")
    void enforcesPerIpLoginRateLimit() throws Exception {
        appProperties.getRateLimit().setLoginPerIpPerMinute(3);
        String body = objectMapper.writeValueAsString(new LoginRequest("01099991234", "WrongPass#123"));

        for (int i = 0; i < 3; i++) {
            mockMvc.perform(post("/api/v1/auth/login")
                            .header("X-Forwarded-For", "198.51.100.42")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isUnauthorized());
        }

        // 4th attempt from the same IP -> 429 SEC-010 with Retry-After header
        mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Forwarded-For", "198.51.100.42")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("SEC-010"))
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER));

        // Different IP is unaffected
        mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Forwarded-For", "198.51.100.99")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("ID-012: Global daily SMS cap and emergency circuit breaker block OTP pumping with 429 and zero SMS sent")
    void globalDailyCapAndCircuitBreakerPreventSmsPumping() throws Exception {
        appProperties.getRateLimit().setOtpGlobalDailyCap(2);

        // Phone 1 & Phone 2 consume the daily global cap of 2
        mockMvc.perform(post("/api/v1/auth/register")
                        .header("X-Forwarded-For", "203.0.113.1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new StudentRegistrationRequest(
                                "01112340902", "طالب واحد", "CapPass#2026", GradeLevel.SEC_1, "قنا", null, null))))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/auth/register")
                        .header("X-Forwarded-For", "203.0.113.2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new StudentRegistrationRequest(
                                "01112340903", "طالب اثنين", "CapPass#2026", GradeLevel.SEC_1, "الأقصر", null, null))))
                .andExpect(status().isCreated());

        // Phone 3 hits global daily cap -> 429 SEC-007 and ZERO SMS dispatched!
        mockMvc.perform(post("/api/v1/auth/register")
                        .header("X-Forwarded-For", "203.0.113.3")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new StudentRegistrationRequest(
                                "01112340904", "طالب ثلاثة", "CapPass#2026", GradeLevel.SEC_1, "أسوان", null, null))))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("SEC-007"));
        assertThat(mockLoggingSmsProvider.getDispatchCount("01112340904")).isZero();

        // Emergency circuit breaker toggle blocks immediately even with plenty of quota
        appProperties.getRateLimit().setOtpGlobalDailyCap(5000);
        appProperties.getRateLimit().setOtpCircuitBreakerOpen(true);

        mockMvc.perform(post("/api/v1/auth/register")
                        .header("X-Forwarded-For", "203.0.113.4")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new StudentRegistrationRequest(
                                "01112340905", "طالب قاطع دائرة", "CapPass#2026", GradeLevel.SEC_2, "سوهاج", null, null))))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("SEC-007"));
        assertThat(mockLoggingSmsProvider.getDispatchCount("01112340905")).isZero();
    }

    @Test
    @DisplayName("ID-012: Optional CAPTCHA/Turnstile guard rejects missing token with 403 SEC-011 and zero SMS, passes with valid token")
    void captchaGuardBlocksMissingTokenAndAllowsValidToken() throws Exception {
        appProperties.getRateLimit().setCaptchaEnabled(true);
        StudentRegistrationRequest req = new StudentRegistrationRequest(
                "01512340906", "طالب كابتشا", "CaptchaPass#2026", GradeLevel.SEC_3, "المنيا", null, null);

        // Missing X-Captcha-Token -> 403 SEC-011, 0 SMS sent
        mockMvc.perform(post("/api/v1/auth/register")
                        .header("X-Forwarded-For", "203.0.113.50")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SEC-011"));
        assertThat(mockLoggingSmsProvider.getDispatchCount("01512340906")).isZero();

        // Valid X-Captcha-Token -> 201 Created, SMS dispatched
        mockMvc.perform(post("/api/v1/auth/register")
                        .header("X-Forwarded-For", "203.0.113.50")
                        .header(CaptchaVerifier.CAPTCHA_HEADER, "turnstile-valid-token-xyz")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated());
        assertThat(mockLoggingSmsProvider.getDispatchCount("01512340906")).isEqualTo(1);
    }

    @Test
    @DisplayName("DEF-003 Regression: Shared Egypt CGNAT / study-center IP allows >limit distinct valid student logins while still blocking password sprays")
    void sharedCgnatIpAllowsDistinctValidStudentsWhileBlockingPasswordSpray() throws Exception {
        appProperties.getRateLimit().setLoginPerIpPerMinute(4);
        String sharedCgnatIp = "41.234.10.77";
        String pass = "CgnatValid#2026";
        String hash = passwordHashService.hash(pass);

        for (int i = 1; i <= 12; i++) {
            String phone = String.format(java.util.Locale.ROOT, "0129988%04d", i);
            userLifecycleService.createStudentAccount(
                    phone, null, hash, "طالب سنتر " + i, GradeLevel.SEC_3, "أسيوط", null, true);
            mockMvc.perform(post("/api/v1/auth/login")
                            .header("X-Forwarded-For", sharedCgnatIp)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    new LoginRequest(phone, pass, "cgnat-fp-" + i, "Android"))))
                    .andExpect(status().isOk());
        }

        // Now spray 4 wrong-password attempts from the same CGNAT IP -> 401, and 5th wrong attempt -> 429 SEC-010
        for (int i = 1; i <= 4; i++) {
            String targetPhone = String.format(java.util.Locale.ROOT, "0107766%04d", i);
            mockMvc.perform(post("/api/v1/auth/login")
                            .header("X-Forwarded-For", sharedCgnatIp)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new LoginRequest(targetPhone, "WrongSpray#99"))))
                    .andExpect(status().isUnauthorized());
        }

        mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Forwarded-For", sharedCgnatIp)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest("01077669999", "WrongSpray#99"))))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("SEC-010"));
    }

    @Test
    @DisplayName("PROD-CFG-01 Regression: Untrusted remote peer rotating forged X-Forwarded-For headers CANNOT bypass login rate limit")
    void forgedXForwardedForFromUntrustedClientCannotBypassRateLimit() throws Exception {
        appProperties.getRateLimit().setLoginPerIpPerMinute(3);
        String body = objectMapper.writeValueAsString(new LoginRequest("01099998877", "WrongPass#123"));

        for (int i = 1; i <= 3; i++) {
            final int attempt = i;
            mockMvc.perform(post("/api/v1/auth/login")
                            .with(req -> {
                                req.setRemoteAddr("203.0.113.77"); // Untrusted public internet peer
                                return req;
                            })
                            .header("X-Forwarded-For", "198.51.100." + attempt) // Rotating forged header!
                            .header("X-Real-IP", "192.0.2." + attempt)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isUnauthorized());
        }

        // 4th attempt from SAME untrusted peer with ANOTHER forged XFF -> MUST still be blocked with 429 SEC-010!
        mockMvc.perform(post("/api/v1/auth/login")
                        .with(req -> {
                            req.setRemoteAddr("203.0.113.77");
                            return req;
                        })
                        .header("X-Forwarded-For", "198.51.100.250")
                        .header("X-Real-IP", "192.0.2.250")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("SEC-010"));
    }
}
