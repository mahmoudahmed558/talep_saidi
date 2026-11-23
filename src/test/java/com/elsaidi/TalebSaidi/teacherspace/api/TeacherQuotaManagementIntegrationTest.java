package com.elsaidi.TalebSaidi.teacherspace.api;

import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.common.security.TeacherQuotaGuard;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.identity.api.LoginRequest;
import com.elsaidi.TalebSaidi.identity.api.UserAccountView;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.GradeLevel;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.identity.domain.UserStatus;
import com.elsaidi.TalebSaidi.teacherspace.application.TeacherSpaceService;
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

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Comprehensive integration test suite for ADM-003 (Teacher Quota Management).
 * Verifies quota updating, validation against negative or nonsensical values,
 * protection against lowering quotas below current consumption, audit trail recording,
 * and enforcement on live operations.
 */
@SpringBootTest
@EnabledIf("isPostgres18Available")
class TeacherQuotaManagementIntegrationTest {

    private static Postgres18TestServer postgres;

    @Autowired private WebApplicationContext webApplicationContext;
    @Autowired private UserLifecycleService userLifecycleService;
    @Autowired private PasswordHashService passwordHashService;
    @Autowired private TeacherSpaceService teacherSpaceService;
    @Autowired private TeacherQuotaGuard teacherQuotaGuard;
    @Autowired private RateLimitStore rateLimitStore;
    @Autowired private JdbcTemplate jdbcTemplate;

    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper();

    private static boolean seeded = false;
    private static UUID adminUserId;
    private static String adminToken;
    private static UUID teacherUserId;
    private static String teacherToken;
    private static UUID studentUserId;
    private static String studentToken;
    private static UUID staffUserId;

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
            seedTestEnvironment();
            seeded = true;
        }
    }

    private void seedTestEnvironment() throws Exception {
        String hash = passwordHashService.hash(DEFAULT_PASSWORD);
        String runId = String.valueOf(System.currentTimeMillis()).substring(7);

        // 1. Super Admin
        String adminPhone = "010" + runId + "01";
        UserAccountView adminUser = userLifecycleService.createAccount(
                adminPhone, "admin-q-" + runId + "@saidi.com", hash, "Super Admin Quotas", UserRole.SUPER_ADMIN, true);
        adminUserId = adminUser.id();
        adminToken = loginAndGetAccessToken(adminPhone, DEFAULT_PASSWORD);

        // 2. Teacher with active space
        String teacherPhone = "010" + runId + "02";
        UserAccountView teacherUser = userLifecycleService.createAccount(
                teacherPhone, "teacher-q-" + runId + "@saidi.com", hash, "Teacher Quotas", UserRole.TEACHER, true);
        teacherUserId = teacherUser.id();
        teacherToken = loginAndGetAccessToken(teacherPhone, DEFAULT_PASSWORD);

        mockMvc.perform(post("/api/v1/admin/teachers")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                teacherUserId, "Mr Quotas Teacher", "mr-quotas-" + runId, "PHYSICS", "Teacher for Quota Testing",
                                100, 2, 50, 1000
                        ))))
                .andExpect(status().isCreated());

        // 3. Student
        String studentPhone = "010" + runId + "03";
        UserAccountView studentUser = userLifecycleService.createStudentAccount(
                studentPhone, "student-q-" + runId + "@saidi.com", hash, "Student Quotas", GradeLevel.SEC_1, "ASYUT", null, true);
        studentUserId = studentUser.id();
        studentToken = loginAndGetAccessToken(studentPhone, DEFAULT_PASSWORD);

        // 4. Staff Assistant attached to the teacher
        String staffPhone = "010" + runId + "04";
        UserAccountView staffUser = userLifecycleService.createAccount(
                staffPhone, "staff-q-" + runId + "@saidi.com", hash, "Staff Assistant", UserRole.MODERATOR, true);
        staffUserId = staffUser.id();

        // Insert staff membership into teacher_staff
        jdbcTemplate.update(
                "INSERT INTO teacher_staff (teacher_id, staff_user_id, status) VALUES (?, ?, 'ACTIVE')",
                teacherUserId, staffUserId
        );
    }

    private String loginAndGetAccessToken(String phone, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(phone, password))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString())
                .at("/data/accessToken/accessToken").asText();
    }

    @Test
    @DisplayName("ADM-003: Access Control: Non-admin users should be strictly rejected from updating teacher quotas")
    void accessControl_nonAdminUsersShouldBeForbiddenFromUpdatingQuotas() throws Exception {
        UpdateTeacherQuotasRequest request = new UpdateTeacherQuotasRequest(
                500, 5, 100, 2000, "Routine upgrade"
        );

        // 1. Unauthenticated -> 401
        mockMvc.perform(put("/api/v1/admin/teachers/" + teacherUserId + "/quotas")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isUnauthorized());

        // 2. Student -> 403
        mockMvc.perform(put("/api/v1/admin/teachers/" + teacherUserId + "/quotas")
                        .header("Authorization", "Bearer " + studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isForbidden());

        // 3. Teacher -> 403
        mockMvc.perform(put("/api/v1/admin/teachers/" + teacherUserId + "/quotas")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("ADM-003: Super Admin should update teacher quotas and record mandatory audit log")
    void updateQuotas_superAdminShouldSucceed_andAuditLogRecorded() throws Exception {
        UpdateTeacherQuotasRequest request = new UpdateTeacherQuotasRequest(
                5000, 10, 200, 5000, "Seasonal capacity upgrade for midterm revision"
        );

        mockMvc.perform(put("/api/v1/admin/teachers/" + teacherUserId + "/quotas")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.maxStudents").value(5000))
                .andExpect(jsonPath("$.data.maxStaff").value(10))
                .andExpect(jsonPath("$.data.maxVideoAssets").value(200))
                .andExpect(jsonPath("$.data.maxVideoMinutes").value(5000));

        // Verify audit log record
        List<Map<String, Object>> auditLogs = jdbcTemplate.queryForList(
                "SELECT * FROM audit_log WHERE action = 'TEACHER_QUOTA_UPDATED' AND entity_id = ? ORDER BY id DESC LIMIT 1",
                teacherUserId.toString()
        );
        assertThat(auditLogs).hasSize(1);
        Map<String, Object> log = auditLogs.get(0);
        assertThat(log.get("actor_id")).isEqualTo(adminUserId);
        assertThat(log.get("meta").toString()).contains("5000");
        assertThat(log.get("meta").toString()).contains("Seasonal capacity upgrade");
    }

    @Test
    @DisplayName("ADM-003: Updating quotas with nonsensical or invalid boundary values should fail validation")
    void updateQuotas_negativeOrNonsensicalValues_shouldFailValidation() throws Exception {
        // maxStudents must be >= 1
        UpdateTeacherQuotasRequest zeroStudents = new UpdateTeacherQuotasRequest(
                0, 5, 50, 1000, "Invalid zero students"
        );
        mockMvc.perform(put("/api/v1/admin/teachers/" + teacherUserId + "/quotas")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(zeroStudents)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("GEN-002"));

        // maxStaff cannot be negative
        UpdateTeacherQuotasRequest negativeStaff = new UpdateTeacherQuotasRequest(
                100, -1, 50, 1000, "Invalid negative staff"
        );
        mockMvc.perform(put("/api/v1/admin/teachers/" + teacherUserId + "/quotas")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(negativeStaff)))
                .andExpect(status().isBadRequest());

        // Reason is mandatory and cannot be < 5 characters
        UpdateTeacherQuotasRequest shortReason = new UpdateTeacherQuotasRequest(
                100, 5, 50, 1000, "no"
        );
        mockMvc.perform(put("/api/v1/admin/teachers/" + teacherUserId + "/quotas")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(shortReason)))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("ADM-003: Reducing quota below currently active consumption should be rejected with 400 QUOTA_INVALID_VALUE")
    void updateQuotas_reductionBelowCurrentConsumption_shouldBeRejectedWith400() throws Exception {
        // Teacher has 1 active staff member already seeded
        UpdateTeacherQuotasRequest reduceBelowStaff = new UpdateTeacherQuotasRequest(
                5000, 0, 200, 5000, "Trying to set staff limit below current consumption of 1"
        );

        mockMvc.perform(put("/api/v1/admin/teachers/" + teacherUserId + "/quotas")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(reduceBelowStaff)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ADM-003"));
    }

    @Test
    @DisplayName("ADM-003: Quota enforcement: live ceilings should immediately govern consumption operations")
    void quotaEnforcement_liveCeilingsShouldGovernOperations() throws Exception {
        // 1. Lower staff limit to exactly 1 (current consumption)
        UpdateTeacherQuotasRequest capStaffAtOne = new UpdateTeacherQuotasRequest(
                5000, 1, 200, 5000, "Cap staff at current consumption"
        );
        mockMvc.perform(put("/api/v1/admin/teachers/" + teacherUserId + "/quotas")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(capStaffAtOne)))
                .andExpect(status().isOk());

        // 2. Attempting to add staff should now immediately be blocked by TeacherQuotaGuard
        assertThatThrownBy(() -> teacherQuotaGuard.assertCanAddStaff(teacherUserId))
                .isInstanceOf(com.elsaidi.TalebSaidi.common.exception.BusinessException.class)
                .hasMessageContaining("maximum staff limit of 1");

        // 3. Admin raises staff limit to 5
        UpdateTeacherQuotasRequest expandStaff = new UpdateTeacherQuotasRequest(
                5000, 5, 200, 5000, "Expand staff to 5"
        );
        mockMvc.perform(put("/api/v1/admin/teachers/" + teacherUserId + "/quotas")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(expandStaff)))
                .andExpect(status().isOk());

        // 4. Asserting can add staff now succeeds cleanly without throwing!
        teacherQuotaGuard.assertCanAddStaff(teacherUserId);
    }
}
