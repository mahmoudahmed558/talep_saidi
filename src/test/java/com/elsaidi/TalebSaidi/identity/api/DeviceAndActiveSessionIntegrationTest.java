package com.elsaidi.TalebSaidi.identity.api;

import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.identity.application.ActiveSessionStore;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.GradeLevel;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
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
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@EnabledIf("isPostgres18Available")
class DeviceAndActiveSessionIntegrationTest {

    private static final String REFRESH_COOKIE = "refresh_token";
    private static Postgres18TestServer postgres;

    @Autowired private WebApplicationContext webApplicationContext;
    @Autowired private UserLifecycleService userLifecycleService;
    @Autowired private PasswordHashService passwordHashService;
    @Autowired private ActiveSessionStore activeSessionStore;
    @Autowired(required = false) private RedisTemplate<String, Object> originalRedisTemplate;
    @Autowired private RateLimitStore rateLimitStore;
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
        rateLimitStore.resetLocalCounters();
        activeSessionStore.setRedisTemplate(originalRedisTemplate);
    }

    @AfterEach
    void restoreRedis() {
        activeSessionStore.setRedisTemplate(originalRedisTemplate);
    }

    private record LoginResult(String accessToken, String refreshToken, UUID sessionId) {
    }

    private LoginResult loginWithDevice(String phone, String password, String fp, String label) throws Exception {
        LoginRequest req = new LoginRequest(phone, password, fp, label);
        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode root = objectMapper.readTree(res.getResponse().getContentAsString());
        String access = root.at("/data/accessToken/accessToken").asText();
        UUID sessionId = UUID.fromString(root.at("/data/sessionId").asText());
        String setCookie = res.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        String prefix = REFRESH_COOKIE + "=";
        int start = setCookie.indexOf(prefix) + prefix.length();
        String refresh = setCookie.substring(start, setCookie.indexOf(';', start));
        return new LoginResult(access, refresh, sessionId);
    }

    @Test
    @DisplayName("ID-010 & D-021: Student is strictly limited to 1 registered device; 2nd device and omitted fingerprint are blocked (403 SEC-008)")
    void studentLimitedToSingleRegisteredDevice() throws Exception {
        String phone = "01012340801";
        String pass = "DevicePass#2026";
        UserAccountView student = userLifecycleService.createStudentAccount(
                phone, null, passwordHashService.hash(pass), "طالب جهاز واحد",
                GradeLevel.SEC_3, "أسيوط", null, true);

        // 1. Login from Device A -> succeeds and stores hashed fingerprint (never raw)
        LoginResult deviceALogin = loginWithDevice(phone, pass, "raw-fp-android-galaxy-a55", "Samsung A55");

        String storedHash = jdbc.queryForObject(
                "SELECT fingerprint_hash FROM devices WHERE user_id = ? AND status = 'ACTIVE'",
                String.class, student.id());
        assertThat(storedHash)
                .hasSize(64)
                .matches("^[0-9a-f]{64}$")
                .doesNotContain("raw-fp-android-galaxy-a55");

        // GET /api/v1/auth/devices lists 1 device and never exposes fingerprintHash
        String devicesJson = mockMvc.perform(get("/api/v1/auth/devices")
                        .header("Authorization", "Bearer " + deviceALogin.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].label").value("Samsung A55"))
                .andExpect(jsonPath("$.data[0].status").value("ACTIVE"))
                .andReturn().getResponse().getContentAsString();
        assertThat(devicesJson).doesNotContain(storedHash).doesNotContain("raw-fp-android-galaxy-a55");

        // 2. Attempt login from Device B -> BLOCKED with 403 SEC-008 (D-021: max 1 device per student)
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new LoginRequest(phone, pass, "raw-fp-second-iphone-15", "iPhone 15"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SEC-008"));

        // 3. Attempt bypass by omitting deviceFingerprint -> STILL BLOCKED with 403 SEC-008
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(phone, pass))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SEC-008"));
    }

    @Test
    @DisplayName("ID-010 DoD: Re-login immediately invalidates the old session's Access Token (401)")
    void oldSessionAccessTokenRejectedImmediatelyAfterReplacement() throws Exception {
        String phone = "01012340802";
        String pass = "SessionPass#2026";
        userLifecycleService.createStudentAccount(
                phone, null, passwordHashService.hash(pass), "طالب جلسة واحدة",
                GradeLevel.SEC_2, "سوهاج", null, true);

        // Session 1 on Device A
        LoginResult session1 = loginWithDevice(phone, pass, "fp-same-device-802", "Chrome Mobile");
        mockMvc.perform(get("/api/v1/auth/devices")
                        .header("Authorization", "Bearer " + session1.accessToken()))
                .andExpect(status().isOk());

        // Session 2 on SAME Device A -> replaces Session 1 immediately
        LoginResult session2 = loginWithDevice(phone, pass, "fp-same-device-802", "Chrome Mobile");
        assertThat(session2.sessionId()).isNotEqualTo(session1.sessionId());

        // Session 1 Access Token is IMMEDIATELY rejected with 401 before its 15-min expiry!
        mockMvc.perform(get("/api/v1/auth/devices")
                        .header("Authorization", "Bearer " + session1.accessToken()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SEC-001"));

        // Session 2 Access Token works cleanly
        mockMvc.perform(get("/api/v1/auth/devices")
                        .header("Authorization", "Bearer " + session2.accessToken()))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("ID-010: SUPPORT/SUPER_ADMIN device reset revokes old device & session and lets student bind a new device; student self-reset forbidden")
    void supportResetRevokesDeviceAndSessionAndAllowsNewDevice() throws Exception {
        String studentPhone = "01112340803";
        String supportPhone = "01112340899";
        String pass = "ResetPass#2026";

        UserAccountView student = userLifecycleService.createStudentAccount(
                studentPhone, null, passwordHashService.hash(pass), "طالب تغيير جهاز",
                GradeLevel.SEC_3, "قنا", null, true);

        UserAccountView support = userLifecycleService.createPendingAccount(
                supportPhone, null, passwordHashService.hash(pass), "موظف دعم فني", UserRole.SUPPORT);
        userLifecycleService.activateAccount(support.id(), Instant.now());

        LoginResult studentSessionA = loginWithDevice(studentPhone, pass, "fp-old-broken-phone", "Old Phone");
        LoginResult supportSession = loginWithDevice(supportPhone, pass, "fp-support-desk", "Support PC");

        // Student CANNOT reset their own device (403 Forbidden)
        mockMvc.perform(post("/api/v1/auth/users/" + student.id() + "/devices/reset")
                        .header("Authorization", "Bearer " + studentSessionA.accessToken()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SEC-002"));

        // SUPPORT resets the student's device -> 200 OK
        mockMvc.perform(post("/api/v1/auth/users/" + student.id() + "/devices/reset")
                        .header("Authorization", "Bearer " + supportSession.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.revokedDevicesCount").value(1))
                .andExpect(jsonPath("$.data.revokedRefreshTokensCount").value(1));

        // Old access token and old refresh token are immediately dead
        mockMvc.perform(get("/api/v1/auth/devices")
                        .header("Authorization", "Bearer " + studentSessionA.accessToken()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .header("X-Requested-With", "XMLHttpRequest")
                        .cookie(new Cookie(REFRESH_COOKIE, studentSessionA.refreshToken())))
                .andExpect(status().isUnauthorized());

        // Student can now log in on brand-new Device B!
        LoginResult studentSessionB = loginWithDevice(studentPhone, pass, "fp-brand-new-phone", "New Phone");
        mockMvc.perform(get("/api/v1/auth/devices")
                        .header("Authorization", "Bearer " + studentSessionB.accessToken()))
                .andExpect(status().isOk());

        // Attempting to log back in on old revoked Device A while Device B is ACTIVE -> BLOCKED (403 SEC-008)
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new LoginRequest(studentPhone, pass, "fp-old-broken-phone", "Old Phone"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SEC-008"));
    }

    @Test
    @DisplayName("ID-010: Redis restart (empty cache) and Redis outage fall back transparently to PostgreSQL active_session_id")
    @SuppressWarnings("unchecked")
    void redisRestartAndOutageFallbackToPostgresSourceOfTruth() throws Exception {
        String phone = "01212340804";
        String pass = "RedisPass#2026";
        userLifecycleService.createStudentAccount(
                phone, null, passwordHashService.hash(pass), "طالب اختبار ريديس",
                GradeLevel.SEC_1, "الأقصر", null, true);

        LoginResult session1 = loginWithDevice(phone, pass, "fp-redis-test-device", "Redmi Note");
        LoginResult session2 = loginWithDevice(phone, pass, "fp-redis-test-device", "Redmi Note");

        // 1. Simulate Redis restart (cache wiped -> opsForValue().get returns null)
        RedisTemplate<String, Object> restartedRedis = Mockito.mock(RedisTemplate.class);
        ValueOperations<String, Object> emptyOps = Mockito.mock(ValueOperations.class);
        when(restartedRedis.opsForValue()).thenReturn(emptyOps);
        when(emptyOps.get(anyString())).thenReturn(null);
        activeSessionStore.setRedisTemplate(restartedRedis);

        // Live session2 succeeds via PostgreSQL fallback; replaced session1 is STILL rejected!
        mockMvc.perform(get("/api/v1/auth/devices")
                        .header("Authorization", "Bearer " + session2.accessToken()))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/auth/devices")
                        .header("Authorization", "Bearer " + session1.accessToken()))
                .andExpect(status().isUnauthorized());

        // 2. Simulate full Redis outage (connection failure exception)
        RedisTemplate<String, Object> downRedis = Mockito.mock(RedisTemplate.class);
        ValueOperations<String, Object> failingOps = Mockito.mock(ValueOperations.class);
        when(downRedis.opsForValue()).thenReturn(failingOps);
        when(failingOps.get(anyString())).thenThrow(new RedisConnectionFailureException("Redis connection refused"));
        activeSessionStore.setRedisTemplate(downRedis);

        mockMvc.perform(get("/api/v1/auth/devices")
                        .header("Authorization", "Bearer " + session2.accessToken()))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/auth/devices")
                        .header("Authorization", "Bearer " + session1.accessToken()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("ID-010: Non-student roles (TEACHER) can switch devices while still enforcing Single Active Session (D-013)")
    void teacherCanSwitchDevicesWhileSingleActiveSessionApplies() throws Exception {
        String teacherPhone = "01512340805";
        String pass = "TeacherPass#2026";
        UserAccountView teacher = userLifecycleService.createPendingAccount(
                teacherPhone, null, passwordHashService.hash(pass), "أستاذ فيزياء", UserRole.TEACHER);
        userLifecycleService.activateAccount(teacher.id(), Instant.now());

        LoginResult phoneSession = loginWithDevice(teacherPhone, pass, "fp-teacher-phone", "Teacher Phone");
        LoginResult laptopSession = loginWithDevice(teacherPhone, pass, "fp-teacher-laptop", "Teacher Laptop");

        // Old phone session is immediately terminated; new laptop session is active
        mockMvc.perform(get("/api/v1/auth/devices")
                        .header("Authorization", "Bearer " + phoneSession.accessToken()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/auth/devices")
                        .header("Authorization", "Bearer " + laptopSession.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2));
    }
}
