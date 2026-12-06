package com.elsaidi.TalebSaidi.identity.api;

import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.identity.application.AuthenticationService;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.GradeLevel;
import com.elsaidi.TalebSaidi.identity.domain.User;
import com.elsaidi.TalebSaidi.identity.infrastructure.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@EnabledIf("isPostgres18Available")
class AuthenticationApiIntegrationTest {

    private static Postgres18TestServer postgres;

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private UserLifecycleService userLifecycleService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private AuthenticationService authenticationService;

    @Autowired
    private PasswordHashService passwordHashService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private RateLimitStore rateLimitStore;

    private MockMvc mockMvc;
    private ObjectMapper objectMapper;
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
        objectMapper = new ObjectMapper();
        rateLimitStore.resetLocalCounters();
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
        baseTime = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        authenticationService.setClock(Clock.fixed(baseTime, ZoneOffset.UTC));
    }

    private void advanceClock(Duration duration) {
        baseTime = baseTime.plus(duration);
        authenticationService.setClock(Clock.fixed(baseTime, ZoneOffset.UTC));
    }

    @Test
    @DisplayName("ID-006 & ID-007: Login establishes active_session_id and transparently upgrades legacy cost-10 BCrypt hash to cost-12")
    void loginEstablishesSessionAndTransparentlyRehashesLegacyHash() throws Exception {
        String phone = "01012340601";
        String rawPass = "MySecretPass#1";
        String legacyCost10Hash = new BCryptPasswordEncoder(10).encode(rawPass);

        UserAccountView created = userLifecycleService.createStudentAccount(
                phone,
                "login601@saidi.com",
                legacyCost10Hash,
                "طالب تسجيل الدخول",
                GradeLevel.SEC_3,
                "أسيوط",
                null,
                true
        );

        String responseJson = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(phone, rawPass))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.userId").value(created.id().toString()))
                .andExpect(jsonPath("$.data.sessionId").isNotEmpty())
                .andExpect(jsonPath("$.data.phone").value("+201012340601"))
                .andExpect(jsonPath("$.data.maskedPhone").value("+2010****0601"))
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andReturn().getResponse().getContentAsString();

        JsonNode root = objectMapper.readTree(responseJson);
        UUID sessionId = UUID.fromString(root.at("/data/sessionId").asText());

        User persisted = userRepository.findById(created.id()).orElseThrow();
        assertThat(persisted.getActiveSessionId()).isEqualTo(sessionId);
        // Transparent rehash verification: upgraded from $2a$10$ to $2a$12$
        assertThat(persisted.getPasswordHash()).startsWith("$2a$12$");
        assertThat(passwordHashService.matches(rawPass, persisted.getPasswordHash())).isTrue();
    }

    @Test
    @DisplayName("ID-006 DoD: Non-existent phone and existing phone with wrong password return identical error code and message")
    void antiEnumerationGenericErrorForNonExistentAndWrongPassword() throws Exception {
        String existingPhone = "01012340602";
        userLifecycleService.createStudentAccount(
                existingPhone,
                null,
                passwordHashService.hash("CorrectPass#123"),
                "طالب فحص الرسالة الموحدة",
                GradeLevel.SEC_2,
                "سوهاج",
                null,
                true
        );

        // 1. Non-existent phone number
        String nonExistentErrorJson = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest("01099997777", "AnyPass#123"))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SEC-004"))
                .andExpect(jsonPath("$.message").value("Invalid phone number or password"))
                .andReturn().getResponse().getContentAsString();

        // 2. Existing phone number with wrong password
        String wrongPasswordErrorJson = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(existingPhone, "WrongPass#123"))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SEC-004"))
                .andExpect(jsonPath("$.message").value("Invalid phone number or password"))
                .andReturn().getResponse().getContentAsString();

        JsonNode err1 = objectMapper.readTree(nonExistentErrorJson);
        JsonNode err2 = objectMapper.readTree(wrongPasswordErrorJson);

        assertThat(err1.get("status").asInt()).isEqualTo(err2.get("status").asInt());
        assertThat(err1.get("code").asText()).isEqualTo(err2.get("code").asText());
        assertThat(err1.get("message").asText()).isEqualTo(err2.get("message").asText());
    }

    @Test
    @DisplayName("ID-006: 5 consecutive wrong password attempts lock account for 15 minutes; unlocks after window expires")
    void repeatedWrongPasswordsLockAccountTemporarily() throws Exception {
        String phone = "01112340603";
        String correctPass = "CorrectPass#603";
        UserAccountView created = userLifecycleService.createStudentAccount(
                phone,
                null,
                passwordHashService.hash(correctPass),
                "طالب اختبار القفل المؤقت",
                GradeLevel.SEC_3,
                "قنا",
                null,
                true
        );

        // Submit 5 wrong password attempts
        for (int i = 1; i <= 5; i++) {
            mockMvc.perform(post("/api/v1/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new LoginRequest(phone, "WrongPass#" + i))))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("SEC-004"));

            User afterFail = userRepository.findById(created.id()).orElseThrow();
            assertThat(afterFail.getFailedLoginCount()).isEqualTo(i);
        }

        User lockedUser = userRepository.findById(created.id()).orElseThrow();
        assertThat(lockedUser.getLockedUntil()).isEqualTo(baseTime.plus(Duration.ofMinutes(15)));

        // Attempt 6 with the ACTUAL CORRECT PASSWORD while locked -> STILL rejected with 401 SEC-004!
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(phone, correctPass))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SEC-004"))
                .andExpect(jsonPath("$.message").value("Invalid phone number or password"));

        // Advance clock past the 15-minute lockout window -> login succeeds and resets counters
        advanceClock(Duration.ofMinutes(16));
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(phone, correctPass))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        User unlockedUser = userRepository.findById(created.id()).orElseThrow();
        assertThat(unlockedUser.getFailedLoginCount()).isZero();
        assertThat(unlockedUser.getLockedUntil()).isNull();
    }

    @Test
    @DisplayName("ID-006: Suspended and Pending users cannot log in even with the correct password")
    void suspendedAndPendingUsersBlockedWithGenericError() throws Exception {
        String suspendedPhone = "01212340604";
        String pass = "ValidPass#604";
        UserAccountView created = userLifecycleService.createStudentAccount(
                suspendedPhone,
                null,
                passwordHashService.hash(pass),
                "طالب موقوف",
                GradeLevel.SEC_1,
                "الأقصر",
                null,
                true
        );

        // Suspend the user
        userLifecycleService.suspendAccount(created.id());

        // Attempt login with correct password -> rejected with generic 401 SEC-004
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(suspendedPhone, pass))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SEC-004"))
                .andExpect(jsonPath("$.message").value("Invalid phone number or password"));

        User suspendedInDb = userRepository.findById(created.id()).orElseThrow();
        assertThat(suspendedInDb.getActiveSessionId()).isNull();

        // Pending (unverified) user also blocked
        String pendingPhone = "01212340605";
        userLifecycleService.createStudentAccount(
                pendingPhone,
                null,
                passwordHashService.hash(pass),
                "طالب غير مفعل",
                GradeLevel.SEC_1,
                "أسوان",
                null,
                false
        );

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(pendingPhone, pass))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SEC-004"))
                .andExpect(jsonPath("$.message").value("Invalid phone number or password"));
    }

    @Test
    @DisplayName("ID-006: Logout clears active_session_id, revokes active refresh_tokens, and handles repeated logout idempotently")
    void logoutRevokesSessionAndRefreshTokensAndIsIdempotent() throws Exception {
        String phone = "01512340606";
        String pass = "ValidPass#606";
        UserAccountView created = userLifecycleService.createStudentAccount(
                phone,
                null,
                passwordHashService.hash(pass),
                "طالب تسجيل الخروج",
                GradeLevel.SEC_3,
                "المنيا",
                null,
                true
        );

        // Log in to establish active_session_id
        String loginJson = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(phone, pass))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        String accessToken = objectMapper.readTree(loginJson).at("/data/accessToken/accessToken").asText();

        // Seed an active refresh_token row in PostgreSQL for this user
        UUID refreshId = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO refresh_tokens (id, user_id, family_id, token_hash, expires_at) VALUES (?, ?, ?, ?, ?)",
                refreshId,
                created.id(),
                UUID.randomUUID(),
                "a".repeat(64),
                Timestamp.from(baseTime.plus(Duration.ofDays(7)))
        );

        // 1st Logout call
        // Logout identity comes from the verified bearer token only (no client-supplied ids)
        mockMvc.perform(post("/api/v1/auth/logout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        // Verify active_session_id is NULL and refresh_token is revoked in PostgreSQL
        User afterLogout = userRepository.findById(created.id()).orElseThrow();
        assertThat(afterLogout.getActiveSessionId()).isNull();

        Timestamp revokedAt = jdbcTemplate.queryForObject(
                "SELECT revoked_at FROM refresh_tokens WHERE id = ?",
                Timestamp.class,
                refreshId
        );
        assertThat(revokedAt).isNotNull();

        // 2nd & 3rd Repeated Logout calls (خروج متكرر) -> must succeed idempotently with 200 OK
        mockMvc.perform(post("/api/v1/auth/logout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        mockMvc.perform(post("/api/v1/auth/logout"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));
    }

    @Test
    @DisplayName("ID-007: Password change policy verifies current password, rejects identical password, updates hash, and revokes session")
    void passwordChangePolicyEnforcedAndRevokesActiveSession() throws Exception {
        String phone = "01012340607";
        String oldPass = "OldPassword#2026";
        String newPass = "NewPassword#2026";

        UserAccountView created = userLifecycleService.createStudentAccount(
                phone,
                null,
                passwordHashService.hash(oldPass),
                "طالب تغيير كلمة السر",
                GradeLevel.SEC_2,
                "أسيوط",
                null,
                true
        );

        // Establish active session and capture the bearer token
        String changePwLoginJson = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(phone, oldPass))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String accessToken = objectMapper.readTree(changePwLoginJson).at("/data/accessToken/accessToken").asText();

        // 1. Wrong current password -> 401 SEC-004
        mockMvc.perform(post("/api/v1/auth/change-password")
                        .header("Authorization", "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChangePasswordRequest("WrongCurrent#1", newPass))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SEC-004"));

        // 2. Identical new password -> 400 GEN-002
        mockMvc.perform(post("/api/v1/auth/change-password")
                        .header("Authorization", "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChangePasswordRequest(oldPass, oldPass))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("GEN-002"));

        // 3. Valid password change -> 200 OK
        mockMvc.perform(post("/api/v1/auth/change-password")
                        .header("Authorization", "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChangePasswordRequest(oldPass, newPass))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        // Verify session was revoked
        User updatedUser = userRepository.findById(created.id()).orElseThrow();
        assertThat(updatedUser.getActiveSessionId()).isNull();

        // Old password no longer works
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(phone, oldPass))))
                .andExpect(status().isUnauthorized());

        // New password works
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(phone, newPass))))
                .andExpect(status().isOk());
    }
}
