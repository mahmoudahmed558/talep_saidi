package com.elsaidi.TalebSaidi.teacherspace.api;

import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.identity.api.LoginRequest;
import com.elsaidi.TalebSaidi.identity.api.SupportActionReasonRequest;
import com.elsaidi.TalebSaidi.identity.api.SupportResendOtpRequest;
import com.elsaidi.TalebSaidi.identity.api.UserAccountView;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.GradeLevel;
import com.elsaidi.TalebSaidi.identity.domain.OtpPurpose;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.identity.domain.UserStatus;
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
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Full integration test suite for ADM-001 (Super Admin Teacher Management) and ADM-004 (Student Support Tools).
 */
@SpringBootTest
@EnabledIf("isPostgres18Available")
class AdminAndSupportIntegrationTest {

    private static Postgres18TestServer postgres;

    @Autowired private WebApplicationContext webApplicationContext;
    @Autowired private UserLifecycleService userLifecycleService;
    @Autowired private PasswordHashService passwordHashService;
    @Autowired private RateLimitStore rateLimitStore;
    @Autowired private JdbcTemplate jdbcTemplate;

    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper();

    private static boolean seeded = false;
    private static UUID adminUserId;
    private static String adminToken;
    private static UUID supportUserId;
    private static String supportToken;
    private static UUID studentUserId;
    private static String studentToken;
    private static String studentPhone;
    private static UUID teacherUserId;
    private static String teacherToken;

    private static final String DEFAULT_PASSWORD = "StrongP@ssw0rd!123";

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
    void setUp() throws Exception {
        mockMvc = MockMvcBuilders
                .webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();

        rateLimitStore.resetLocalCounters();

        if (!seeded) {
            String hash = passwordHashService.hash(DEFAULT_PASSWORD);
            String runId = String.valueOf(System.currentTimeMillis()).substring(7);

            // 1. Super Admin
            String adminPhone = "010" + runId + "01";
            UserAccountView adm = userLifecycleService.createAccount(
                    adminPhone, "adm-" + runId + "@test.com", hash, "مدير عام المنصة", UserRole.SUPER_ADMIN, true);
            adminUserId = adm.id();
            adminToken = loginAndGetToken(adminPhone, DEFAULT_PASSWORD);

            // 2. Support personnel
            String supPhone = "010" + runId + "02";
            UserAccountView sup = userLifecycleService.createAccount(
                    supPhone, "sup-" + runId + "@test.com", hash, "مسؤول الدعم الفني", UserRole.SUPPORT, true);
            supportUserId = sup.id();
            supportToken = loginAndGetToken(supPhone, DEFAULT_PASSWORD);

            // 3. Student
            studentPhone = "010" + runId + "03";
            UserAccountView std = userLifecycleService.createStudentAccount(
                    studentPhone, "std-" + runId + "@test.com", hash, "طالب تجريبي", GradeLevel.SEC_3, "أسيوط", null, true);
            studentUserId = std.id();
            studentToken = loginAndGetToken(studentPhone, DEFAULT_PASSWORD);

            // 4. Initial Teacher
            String tchPhone = "010" + runId + "04";
            UserAccountView tch = userLifecycleService.createAccount(
                    tchPhone, "tch-" + runId + "@test.com", hash, "أستاذ تجريبي", UserRole.TEACHER, true);
            teacherUserId = tch.id();
            teacherToken = loginAndGetToken(tchPhone, DEFAULT_PASSWORD);

            // Provision initial teacher space
            mockMvc.perform(post("/api/v1/admin/teachers")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                    teacherUserId, "أستاذ الكيمياء", "init-teacher-" + runId, "كيمياء", "نبذة", 1000, 5, 100, 3000
                            ))))
                    .andExpect(status().isCreated());

            seeded = true;
        }
    }

    // =========================================================================
    // ADM-001 Tests: Super Admin Teacher Space Lifecycle & Management
    // =========================================================================

    @Test
    @DisplayName("ADM-001: Super Admin can list teacher spaces with pagination and query filters")
    void adminTeachers_listAndSearchWithPagination() throws Exception {
        // Query all
        mockMvc.perform(get("/api/v1/admin/teachers")
                        .header("Authorization", "Bearer " + adminToken)
                        .param("page", "0")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.items").isArray())
                .andExpect(jsonPath("$.data.totalElements", greaterThanOrEqualTo(1)))
                .andExpect(jsonPath("$.data.items[0].displayName").isString());

        // Query with status filter
        mockMvc.perform(get("/api/v1/admin/teachers")
                        .header("Authorization", "Bearer " + adminToken)
                        .param("status", "ACTIVE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].status").value("ACTIVE"));
    }

    @Test
    @DisplayName("ADM-001: Super Admin can onboard brand new teacher account and space in one atomic transaction")
    void adminTeachers_onboardNewTeacherAtomic() throws Exception {
        String runId = String.valueOf(System.currentTimeMillis()).substring(7);
        String newTeacherPhone = "010" + runId + "77";
        String newTeacherSlug = "onboarded-prof-" + runId;

        OnboardTeacherRequest req = new OnboardTeacherRequest(
                newTeacherPhone,
                "prof-" + runId + "@saidi.com",
                "TeacherP@ss123!",
                "الأستاذ حمزة الصعيدي",
                newTeacherSlug,
                "فيزياء حديثة",
                "مدرس أول فيزياء بصعيد مصر",
                1500,
                8,
                200,
                5000
        );

        MvcResult res = mockMvc.perform(post("/api/v1/admin/teachers/onboard")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.slug").value(newTeacherSlug))
                .andExpect(jsonPath("$.data.displayName").value("الأستاذ حمزة الصعيدي"))
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andReturn();

        UUID onboardedTeacherId = UUID.fromString(
                objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/userId").asText());

        // Verify teacher can immediately log in
        String onboardedToken = loginAndGetToken(newTeacherPhone, "TeacherP@ss123!");
        assertThat(onboardedToken).isNotBlank();

        // Verify audit log has TEACHER_ACCOUNT_ONBOARDED entry
        List<Map<String, Object>> logs = jdbcTemplate.queryForList(
                "SELECT action, actor_id, entity_id, meta->>'slug' AS slug FROM audit_log WHERE action = 'TEACHER_ACCOUNT_ONBOARDED' AND entity_id = ?",
                onboardedTeacherId.toString()
        );
        assertThat(logs).isNotEmpty();
        assertThat(logs.get(0).get("slug")).isEqualTo(newTeacherSlug);
    }

    @Test
    @DisplayName("ADM-001: Suspending teacher space records operational reason and invalidates active account sessions")
    void adminTeachers_suspendWithReasonAndReactivate() throws Exception {
        String runId = String.valueOf(System.currentTimeMillis()).substring(7);
        String phone = "010" + runId + "88";
        String slug = "suspendable-prof-" + runId;

        mockMvc.perform(post("/api/v1/admin/teachers/onboard")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new OnboardTeacherRequest(
                                phone, "susp-" + runId + "@saidi.com", DEFAULT_PASSWORD, "أستاذ للإيقاف",
                                slug, "لغة عربية", null, 500, 2, 50, 1000
                        ))))
                .andExpect(status().isCreated());

        UUID teacherId = UUID.fromString(jdbcTemplate.queryForObject(
                "SELECT user_id FROM teacher_profiles WHERE slug = ?", String.class, slug));

        // 1. Suspend with explicit reason
        String reasonText = "إيقاف إداري مؤقت لمراجعة مطابقة المحتوى للسياسات التعليمية";
        mockMvc.perform(patch("/api/v1/admin/teachers/" + teacherId + "/suspend")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SuspendTeacherRequest(reasonText))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SUSPENDED"));

        // Verify teacher user account is also SUSPENDED in DB
        String userStatus = jdbcTemplate.queryForObject(
                "SELECT status FROM users WHERE id = ?", String.class, teacherId);
        assertThat(userStatus).isEqualTo("SUSPENDED");

        // Verify audit log entry contains reason
        List<Map<String, Object>> suspLogs = jdbcTemplate.queryForList(
                "SELECT action, meta->>'reason' AS reason, meta->>'previousStatus' AS prev, meta->>'newStatus' AS curr FROM audit_log WHERE entity_id = ? AND action = 'TEACHER_SPACE_SUSPENDED'",
                teacherId.toString()
        );
        assertThat(suspLogs).isNotEmpty();
        assertThat(suspLogs.get(0).get("reason")).isEqualTo(reasonText);
        assertThat(suspLogs.get(0).get("prev")).isEqualTo("ACTIVE");
        assertThat(suspLogs.get(0).get("curr")).isEqualTo("SUSPENDED");

        // 2. Reactivate teacher space
        mockMvc.perform(patch("/api/v1/admin/teachers/" + teacherId + "/activate")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));

        // Verify user account is reactivated to ACTIVE in DB
        String reactivatedUserStatus = jdbcTemplate.queryForObject(
                "SELECT status FROM users WHERE id = ?", String.class, teacherId);
        assertThat(reactivatedUserStatus).isEqualTo("ACTIVE");
    }

    @Test
    @DisplayName("ADM-001: Permanent deletion of teacher spaces is strictly forbidden (BR-13, 400 ADM-001)")
    void adminTeachers_permanentDeletionForbidden() throws Exception {
        mockMvc.perform(delete("/api/v1/admin/teachers/" + teacherUserId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ADM-001"))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("Permanent deletion of teacher spaces is strictly forbidden")));
    }

    @Test
    @DisplayName("ADM-001: Non-superadmin callers (Support, Teacher, Student, Anonymous) are forbidden from teacher admin endpoints")
    void adminTeachers_rbacProtection() throws Exception {
        // SUPPORT -> 403
        mockMvc.perform(get("/api/v1/admin/teachers")
                        .header("Authorization", "Bearer " + supportToken))
                .andExpect(status().isForbidden());

        // TEACHER -> 403
        mockMvc.perform(get("/api/v1/admin/teachers")
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isForbidden());

        // STUDENT -> 403
        mockMvc.perform(get("/api/v1/admin/teachers")
                        .header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isForbidden());

        // Anonymous -> 401
        mockMvc.perform(get("/api/v1/admin/teachers"))
                .andExpect(status().isUnauthorized());
    }

    // =========================================================================
    // ADM-004 Tests: Student Support Tools (Search, Session, Reset, Unlock)
    // =========================================================================

    @Test
    @DisplayName("ADM-004: Support personnel can search students with mandatory reason; non-students excluded")
    void studentSupport_scopedSearchRequiresReason() throws Exception {
        // Without reason -> 400 SUP-002
        mockMvc.perform(get("/api/v1/support/students/search")
                        .header("Authorization", "Bearer " + supportToken)
                        .param("query", "طالب"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SUP-002"));

        // With reason (< 5 chars) -> 400 SUP-002
        mockMvc.perform(get("/api/v1/support/students/search")
                        .header("Authorization", "Bearer " + supportToken)
                        .param("query", "طالب")
                        .param("reason", "no"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SUP-002"));

        // With valid reason -> 200, phone numbers are PII-masked
        mockMvc.perform(get("/api/v1/support/students/search")
                        .header("Authorization", "Bearer " + supportToken)
                        .param("query", "طالب")
                        .param("reason", "متابعة تذكرة شكوى رقم 12345"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isArray())
                .andExpect(jsonPath("$.data", hasSize(greaterThanOrEqualTo(1))))
                .andExpect(jsonPath("$.data[0].maskedPhone").value(org.hamcrest.Matchers.containsString("*")));

        // Search for teacher's name -> must return empty (non-students strictly filtered)
        mockMvc.perform(get("/api/v1/support/students/search")
                        .header("Authorization", "Bearer " + supportToken)
                        .param("query", "أستاذ")
                        .param("reason", "فحص غير مسموح"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isEmpty());
    }

    @Test
    @DisplayName("ADM-004: Support viewing student details succeeds with audit; targeting non-student returns 403 SUP-001")
    void studentSupport_getStudentSummaryAndDenyNonStudent() throws Exception {
        // Target student with valid reason -> 200
        mockMvc.perform(get("/api/v1/support/students/" + studentUserId)
                        .header("Authorization", "Bearer " + supportToken)
                        .param("reason", "التحقق من بيانات اشتراك الطالب للتذكرة"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.userId").value(studentUserId.toString()))
                .andExpect(jsonPath("$.data.maskedPhone").isString());

        // Target teacher -> 403 SUP-001
        mockMvc.perform(get("/api/v1/support/students/" + teacherUserId)
                        .header("Authorization", "Bearer " + supportToken)
                        .param("reason", "محاولة فحص أستاذ من الدعم الفني"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SUP-001"));
    }

    @Test
    @DisplayName("ADM-004: Support can unlock a locked student account caused by failed login attempts")
    void studentSupport_unlockLockedStudent() throws Exception {
        String runId = String.valueOf(System.currentTimeMillis()).substring(7);
        String lockPhone = "010" + runId + "99";
        String hash = passwordHashService.hash(DEFAULT_PASSWORD);

        UserAccountView lockedStd = userLifecycleService.createStudentAccount(
                lockPhone, "locked-" + runId + "@saidi.com", hash, "طالب مقفل", GradeLevel.SEC_1, "المنيا", null, true);

        // Manually lock user in DB simulating 5 failed logins
        jdbcTemplate.update(
                "UPDATE users SET failed_login_count = 5, locked_until = ? WHERE id = ?",
                java.sql.Timestamp.from(Instant.now().plus(Duration.ofMinutes(15))),
                lockedStd.id()
        );

        // Inspect session details before unlock
        mockMvc.perform(get("/api/v1/support/students/" + lockedStd.id() + "/session")
                        .header("Authorization", "Bearer " + supportToken)
                        .param("reason", "فحص سبب قفل حساب الطالب"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isLocked").value(true))
                .andExpect(jsonPath("$.data.failedLoginCount").value(5));

        // Unlock account via support endpoint
        String unlockReason = "مكالمة هاتفية مع ولي الأمر والتحقق من الهوية لفك القفل";
        mockMvc.perform(post("/api/v1/support/students/" + lockedStd.id() + "/unlock")
                        .header("Authorization", "Bearer " + supportToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SupportActionReasonRequest(unlockReason))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        // Verify user in DB is unlocked
        Integer failedCount = jdbcTemplate.queryForObject(
                "SELECT failed_login_count FROM users WHERE id = ?", Integer.class, lockedStd.id());
        assertThat(failedCount).isEqualTo(0);

        // Verify audit log has SUPPORT_STUDENT_UNLOCKED
        List<Map<String, Object>> logs = jdbcTemplate.queryForList(
                "SELECT action, meta->>'reason' AS reason FROM audit_log WHERE action = 'SUPPORT_STUDENT_UNLOCKED' AND entity_id = ?",
                lockedStd.id().toString()
        );
        assertThat(logs).isNotEmpty();
        assertThat(logs.get(0).get("reason")).isEqualTo(unlockReason);
    }

    @Test
    @DisplayName("ADM-004: Support can reset student devices and session with mandatory reason")
    void studentSupport_deviceAndSessionReset() throws Exception {
        mockMvc.perform(post("/api/v1/support/students/" + studentUserId + "/devices/reset")
                        .header("Authorization", "Bearer " + supportToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SupportActionReasonRequest("تغيير هاتف الطالب برغبة ولي الأمر"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        // Verify audit log
        List<Map<String, Object>> logs = jdbcTemplate.queryForList(
                "SELECT action FROM audit_log WHERE action = 'SUPPORT_DEVICE_SESSION_RESET' AND entity_id = ?",
                studentUserId.toString()
        );
        assertThat(logs).isNotEmpty();
    }

    @Test
    @DisplayName("ADM-004: Negative authorization: SUPPORT role cannot modify courses or exams")
    void studentSupport_negativeAuthorizationCannotModifyContent() throws Exception {
        // Support trying to create course -> 403
        mockMvc.perform(post("/api/v1/teacher/courses")
                        .header("Authorization", "Bearer " + supportToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Hacked Course\",\"slug\":\"hacked\",\"gradeLevel\":\"SEC_1\",\"priceMinor\":1000}"))
                .andExpect(status().isForbidden());

        // Support trying to create assessment -> 403
        mockMvc.perform(post("/api/v1/teacher/assessments")
                        .header("Authorization", "Bearer " + supportToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Hacked Exam\"}"))
                .andExpect(status().isForbidden());
    }

    // =========================================================================
    // Helper
    // =========================================================================

    private String loginAndGetToken(String phone, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(phone, password))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString())
                .at("/data/accessToken/accessToken").asText();
    }
}
