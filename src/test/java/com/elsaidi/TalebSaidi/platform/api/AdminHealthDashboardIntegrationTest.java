package com.elsaidi.TalebSaidi.platform.api;

import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.identity.api.LoginRequest;
import com.elsaidi.TalebSaidi.identity.api.UserAccountView;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.GradeLevel;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Comprehensive integration tests for ADM-005 (Health Dashboard & Operational Health Bridge).
 * Verifies strict access control (@SuperAdminOnly), zero secret leakage, safe component status
 * (Database, Storage, Video, Schedulers), runtime metrics, liveness/readiness probes, and actuator safety.
 */
@SpringBootTest
@EnabledIf("isPostgres18Available")
class AdminHealthDashboardIntegrationTest {

    private static Postgres18TestServer postgres;

    @Autowired private WebApplicationContext webApplicationContext;
    @Autowired private UserLifecycleService userLifecycleService;
    @Autowired private PasswordHashService passwordHashService;
    @Autowired private JdbcTemplate jdbcTemplate;

    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private static boolean seeded = false;

    private static final String DEFAULT_PASSWORD = "StrongP@ssw0rd!123";
    private static String adminToken;
    private static String studentToken;
    private static String teacherToken;
    private static String supportToken;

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
    static void registerDynamicProperties(DynamicPropertyRegistry registry) {
        if (postgres != null) {
            registry.add("spring.datasource.url", postgres::getJdbcUrl);
            registry.add("spring.datasource.username", postgres::getUsername);
            registry.add("spring.datasource.password", postgres::getPassword);
        }
    }

    @BeforeEach
    void setUp() throws Exception {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();

        if (!seeded) {
            seedTestUsers();
            seeded = true;
        }
    }

    private void seedTestUsers() throws Exception {
        String hash = passwordHashService.hash(DEFAULT_PASSWORD);
        String runId = String.valueOf(System.currentTimeMillis()).substring(7);

        // 1. Super Admin
        String adminPhone = "010" + runId + "11";
        userLifecycleService.createAccount(
                adminPhone, "admin-health-" + runId + "@saidi.com", hash, "Super Admin", UserRole.SUPER_ADMIN, true);
        adminToken = loginAndGetAccessToken(adminPhone, DEFAULT_PASSWORD);

        // 2. Student
        String studentPhone = "010" + runId + "12";
        userLifecycleService.createStudentAccount(
                studentPhone, "student-health-" + runId + "@saidi.com", hash, "Student User", GradeLevel.SEC_1, "SOHAG", null, true);
        studentToken = loginAndGetAccessToken(studentPhone, DEFAULT_PASSWORD);

        // 3. Teacher
        String teacherPhone = "010" + runId + "13";
        userLifecycleService.createAccount(
                teacherPhone, "teacher-health-" + runId + "@saidi.com", hash, "Teacher User", UserRole.TEACHER, true);
        teacherToken = loginAndGetAccessToken(teacherPhone, DEFAULT_PASSWORD);

        // 4. Support
        String supportPhone = "010" + runId + "14";
        userLifecycleService.createAccount(
                supportPhone, "support-health-" + runId + "@saidi.com", hash, "Support User", UserRole.SUPPORT, true);
        supportToken = loginAndGetAccessToken(supportPhone, DEFAULT_PASSWORD);
    }

    private String loginAndGetAccessToken(String phone, String password) throws Exception {
        LoginRequest login = new LoginRequest(phone, password);
        MvcResult result = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(login)))
                .andExpect(status().isOk())
                .andReturn();

        return objectMapper.readTree(result.getResponse().getContentAsString())
                .at("/data/accessToken/accessToken").asText();
    }

    // =========================================================================
    // 1. Access Control Tests (@SuperAdminOnly)
    // =========================================================================

    @Test
    @DisplayName("Access Control: Anonymous caller must be rejected with 401 Unauthorized")
    void getDashboard_asAnonymous_returns401() throws Exception {
        mockMvc.perform(get("/api/v1/admin/health/dashboard"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    @DisplayName("Access Control: Student caller must be rejected with 403 Forbidden (SEC-002)")
    void getDashboard_asStudent_returns403() throws Exception {
        mockMvc.perform(get("/api/v1/admin/health/dashboard")
                        .header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.code").value("SEC-002"));
    }

    @Test
    @DisplayName("Access Control: Teacher caller must be rejected with 403 Forbidden (SEC-002)")
    void getDashboard_asTeacher_returns403() throws Exception {
        mockMvc.perform(get("/api/v1/admin/health/dashboard")
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.code").value("SEC-002"));
    }

    @Test
    @DisplayName("Access Control: Support caller must be rejected with 403 Forbidden (SEC-002)")
    void getDashboard_asSupport_returns403() throws Exception {
        mockMvc.perform(get("/api/v1/admin/health/dashboard")
                        .header("Authorization", "Bearer " + supportToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.code").value("SEC-002"));
    }

    // =========================================================================
    // 2. Health Dashboard Content & Structure Tests
    // =========================================================================

    @Test
    @DisplayName("Health Dashboard: Super Admin retrieves full operational view successfully")
    void getDashboard_asSuperAdmin_returnsFullOperationalView() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/admin/health/dashboard")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.status").isString())
                .andExpect(jsonPath("$.data.timestamp").isNotEmpty())
                .andExpect(jsonPath("$.data.environment").isNotEmpty())
                // Components
                .andExpect(jsonPath("$.data.components[?(@.name == 'DATABASE')].status").value("UP"))
                .andExpect(jsonPath("$.data.components[?(@.name == 'DATABASE')].details.productName").value("PostgreSQL"))
                .andExpect(jsonPath("$.data.components[?(@.name == 'STORAGE')].status").value("UP"))
                .andExpect(jsonPath("$.data.components[?(@.name == 'STORAGE')].details.freeBytes").isNotEmpty())
                .andExpect(jsonPath("$.data.components[?(@.name == 'VIDEO_PROVIDER')].status").value("UP"))
                // Metrics
                .andExpect(jsonPath("$.data.metrics.heapUsedBytes").isNumber())
                .andExpect(jsonPath("$.data.metrics.heapMaxBytes").isNumber())
                .andExpect(jsonPath("$.data.metrics.activeThreads").isNumber())
                .andExpect(jsonPath("$.data.metrics.jvmUptimeSeconds").isNumber())
                .andReturn();

        String content = result.getResponse().getContentAsString();
        long uptime = objectMapper.readTree(content).at("/data/metrics/jvmUptimeSeconds").asLong();
        assertThat(uptime).isGreaterThanOrEqualTo(0L);
        long heapUsed = objectMapper.readTree(content).at("/data/metrics/heapUsedBytes").asLong();
        assertThat(heapUsed).isGreaterThan(0L);
        int activeThreads = objectMapper.readTree(content).at("/data/metrics/activeThreads").asInt();
        assertThat(activeThreads).isGreaterThanOrEqualTo(1);

        // 3. Definition of Done: Zero infrastructure secrets leaked!
        assertThat(content).doesNotContainIgnoringCase("password");
        assertThat(content).doesNotContain("jdbc:postgresql://");
        assertThat(content).doesNotContain("JWT_SECRET");
        assertThat(content).doesNotContain("taleb_saidi_dev_secret");
        assertThat(content).doesNotContain("BUNNY_STREAM_API_KEY");
    }

    // =========================================================================
    // 3. Schedulers & Distributed Job Lag Inspection
    // =========================================================================

    @Test
    @DisplayName("Health Dashboard: Inspects ShedLock distributed scheduler state")
    void getDashboard_shedLockInspection_reportsJobsCorrectly() throws Exception {
        // Seed a sample shedlock entry
        jdbcTemplate.update("""
                INSERT INTO shedlock (name, lock_until, locked_at, locked_by)
                VALUES ('exam_attempt_auto_submit', NOW() + INTERVAL '30 seconds', NOW(), 'test-node-1')
                ON CONFLICT (name) DO UPDATE
                SET lock_until = EXCLUDED.lock_until,
                    locked_at = EXCLUDED.locked_at,
                    locked_by = EXCLUDED.locked_by
                """);

        mockMvc.perform(get("/api/v1/admin/health/dashboard")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.schedulers[?(@.jobName == 'exam_attempt_auto_submit')].status").value("RUNNING_OR_HELD"))
                .andExpect(jsonPath("$.data.schedulers[?(@.jobName == 'exam_attempt_auto_submit')].lockedBy").value("test-node-1"));
    }

    // =========================================================================
    // 4. Liveness and Readiness Probes
    // =========================================================================

    @Test
    @DisplayName("Liveness Probe: Super Admin checks liveness successfully (200 OK)")
    void getLiveness_asSuperAdmin_returns200() throws Exception {
        mockMvc.perform(get("/api/v1/admin/health/live")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.live").value(true));
    }

    @Test
    @DisplayName("Readiness Probe: Super Admin checks readiness successfully (200 OK)")
    void getReadiness_asSuperAdmin_returns200() throws Exception {
        mockMvc.perform(get("/api/v1/admin/health/ready")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.ready").value(true));
    }

    // =========================================================================
    // 5. Public Actuator Safety (No raw actuator exposure to public)
    // =========================================================================

    @Test
    @DisplayName("Public Actuator Safety: /actuator/health is open for container probes but details are hidden")
    void publicActuatorHealth_returnsBasicStatusWithoutDetails() throws Exception {
        MvcResult result = mockMvc.perform(get("/actuator/health"))
                .andExpect(status().is(org.hamcrest.Matchers.in(java.util.List.of(200, 503))))
                .andExpect(jsonPath("$.status").isNotEmpty())
                .andReturn();

        String content = result.getResponse().getContentAsString();
        // Crucial safety check: details and components must not be leaked to unauthenticated users!
        assertThat(content).doesNotContain("components");
        assertThat(content).doesNotContain("diskSpace");
        assertThat(content).doesNotContain("details");
    }

    @Test
    @DisplayName("Public Actuator Safety: /actuator/metrics is blocked for unauthenticated callers")
    void publicActuatorMetrics_isBlocked() throws Exception {
        mockMvc.perform(get("/actuator/metrics"))
                .andExpect(status().isUnauthorized());
    }
}
