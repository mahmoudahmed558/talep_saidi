package com.elsaidi.TalebSaidi.platform.api;

import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.identity.api.LoginRequest;
import com.elsaidi.TalebSaidi.identity.api.UserAccountView;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.GradeLevel;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.identity.domain.UserStatus;
import com.elsaidi.TalebSaidi.platform.domain.LookupCategory;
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
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Comprehensive integration test suite for ADM-002 (Platform Settings and Lookups).
 * Verifies public config, lookups with Upper Egypt priority, admin CRUD, cache invalidation,
 * optimistic locking, and audit log tracking.
 */
@SpringBootTest
@EnabledIf("isPostgres18Available")
class PlatformSettingsAndLookupsIntegrationTest {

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
    private static UUID studentUserId;
    private static String studentToken;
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
        String adminPhone = "010" + runId + "01";
        UserAccountView adminUser = userLifecycleService.createAccount(
                adminPhone, "admin-" + runId + "@saidi.com", hash, "Super Admin", UserRole.SUPER_ADMIN, true);
        adminUserId = adminUser.id();
        adminToken = loginAndGetAccessToken(adminPhone, DEFAULT_PASSWORD);

        // 2. Student
        String studentPhone = "010" + runId + "02";
        UserAccountView studentUser = userLifecycleService.createStudentAccount(
                studentPhone, "student-" + runId + "@saidi.com", hash, "Student User", GradeLevel.SEC_1, "SOHAG", null, true);
        studentUserId = studentUser.id();
        studentToken = loginAndGetAccessToken(studentPhone, DEFAULT_PASSWORD);

        // 3. Teacher
        String teacherPhone = "010" + runId + "03";
        UserAccountView teacherUser = userLifecycleService.createAccount(
                teacherPhone, "teacher-" + runId + "@saidi.com", hash, "Teacher User", UserRole.TEACHER, true);
        teacherUserId = teacherUser.id();
        teacherToken = loginAndGetAccessToken(teacherPhone, DEFAULT_PASSWORD);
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
    @DisplayName("ADM-002: Public config should return central system settings without leaking admin secrets")
    void publicConfig_shouldReturnSeededSettingsWithoutSecrets() throws Exception {
        mockMvc.perform(get("/api/v1/public/settings/config"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.maintenanceMode").value(false))
                .andExpect(jsonPath("$.data.announcementText").isString())
                .andExpect(jsonPath("$.data.maxFileUploadMb").value(25))
                .andExpect(jsonPath("$.data.publicSettings").isMap())
                // Verify sensitive admin retention settings are NOT exposed in public config
                .andExpect(jsonPath("$.data.publicSettings['retention.video_days']").doesNotExist())
                .andExpect(jsonPath("$.data.publicSettings['retention.audit_log_days']").doesNotExist());
    }

    @Test
    @DisplayName("ADM-002: Public lookups should return active items with Upper Egypt governorates priority (D-007)")
    void publicLookups_shouldReturnAllSeededCategoriesWithUpperEgyptSorting() throws Exception {
        mockMvc.perform(get("/api/v1/public/lookups"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.GRADE_LEVEL", hasSize(3)))
                .andExpect(jsonPath("$.data.GRADE_LEVEL[0].code").value("SEC_1"))
                .andExpect(jsonPath("$.data.SUBJECT", hasSize(greaterThanOrEqualTo(11))))
                .andExpect(jsonPath("$.data.GOVERNORATE", hasSize(greaterThanOrEqualTo(27))))
                // Verify Upper Egypt governorates are sorted first (sortOrder 10..100) per D-007
                .andExpect(jsonPath("$.data.GOVERNORATE[0].code").value("ASYUT"))
                .andExpect(jsonPath("$.data.GOVERNORATE[1].code").value("SOHAG"))
                .andExpect(jsonPath("$.data.GOVERNORATE[2].code").value("QENA"));
    }

    @Test
    @DisplayName("ADM-002: Public lookups by category should filter correctly")
    void publicLookupsByCategory_shouldReturnSpecificLookups() throws Exception {
        mockMvc.perform(get("/api/v1/public/lookups/GRADE_LEVEL"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data", hasSize(3)))
                .andExpect(jsonPath("$.data[0].code").value("SEC_1"))
                .andExpect(jsonPath("$.data[1].code").value("SEC_2"))
                .andExpect(jsonPath("$.data[2].code").value("SEC_3"));
    }

    @Test
    @DisplayName("ADM-002: Access Control: Non-admin users should be strictly rejected from /api/v1/admin/settings and /api/v1/admin/lookups")
    void accessControl_adminSettingsAndLookupsShouldRejectUnauthorizedAndNonAdminUsers() throws Exception {
        // 1. Unauthenticated -> 401
        mockMvc.perform(get("/api/v1/admin/settings"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/admin/lookups"))
                .andExpect(status().isUnauthorized());

        // 2. Student -> 403
        mockMvc.perform(get("/api/v1/admin/settings")
                        .header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/admin/lookups")
                        .header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isForbidden());

        // 3. Teacher -> 403
        mockMvc.perform(get("/api/v1/admin/settings")
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/admin/lookups")
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("ADM-002: Super Admin should list all settings and inspect individual setting by key")
    void adminSettings_listAndGet_shouldReturnAllSettings() throws Exception {
        mockMvc.perform(get("/api/v1/admin/settings")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data", hasSize(greaterThanOrEqualTo(6))));

        mockMvc.perform(get("/api/v1/admin/settings/retention.video_days")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.key").value("retention.video_days"))
                .andExpect(jsonPath("$.data.value").value("30"))
                .andExpect(jsonPath("$.data.valueType").value("INTEGER"))
                .andExpect(jsonPath("$.data.category").value("RETENTION"));
    }

    @Test
    @DisplayName("ADM-002: Super Admin should update setting with validation, audit logging, and cache invalidation")
    void adminSettings_update_shouldSucceed_evictCache_andAudit() throws Exception {
        // 1. Update setting
        UpdateSettingRequest updateRequest = new UpdateSettingRequest(
                "60",
                null,
                "Upgraded retention policy for video archive"
        );

        mockMvc.perform(put("/api/v1/admin/settings/retention.video_days")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateRequest)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.value").value("60"))
                .andExpect(jsonPath("$.data.version").value(1));

        // 2. Verify audit log entry
        List<Map<String, Object>> auditLogs = jdbcTemplate.queryForList(
                "SELECT * FROM audit_log WHERE action = 'PLATFORM_SETTING_UPDATED' AND entity_id = 'retention.video_days' ORDER BY id DESC LIMIT 1"
        );
        assertThat(auditLogs).hasSize(1);
        Map<String, Object> log = auditLogs.get(0);
        assertThat(log.get("actor_id")).isEqualTo(adminUserId);
        assertThat(log.get("meta").toString()).contains("60");
        assertThat(log.get("meta").toString()).contains("Upgraded retention policy");

        // 3. Test Cache Invalidation on public settings: update maintenance mode to true
        UpdateSettingRequest maintenanceReq = new UpdateSettingRequest(
                "true",
                null,
                "Emergency maintenance window"
        );
        mockMvc.perform(put("/api/v1/admin/settings/system.maintenance_mode")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(maintenanceReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.value").value("true"));

        // Verify public config endpoint immediately reflects the change (cache was evicted)
        mockMvc.perform(get("/api/v1/public/settings/config"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.maintenanceMode").value(true));

        // Revert maintenance mode to false
        UpdateSettingRequest revertReq = new UpdateSettingRequest("false", null, "Maintenance concluded");
        mockMvc.perform(put("/api/v1/admin/settings/system.maintenance_mode")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(revertReq)))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("ADM-002: Updating setting with invalid type format should fail with 400 VALIDATION_FAILED")
    void adminSettings_update_invalidValue_shouldFailWithValidationError() throws Exception {
        // Putting a string for an INTEGER setting
        UpdateSettingRequest invalidIntReq = new UpdateSettingRequest(
                "not-a-valid-number",
                null,
                "Invalid integer test"
        );

        mockMvc.perform(put("/api/v1/admin/settings/retention.video_days")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalidIntReq)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("GEN-002"));

        // Putting an invalid boolean
        UpdateSettingRequest invalidBoolReq = new UpdateSettingRequest(
                "maybe",
                null,
                "Invalid boolean test"
        );

        mockMvc.perform(put("/api/v1/admin/settings/system.maintenance_mode")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalidBoolReq)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("GEN-002"));
    }

    @Test
    @DisplayName("ADM-002: Optimistic locking conflict on setting update should return 409 CONCURRENCY_CONFLICT")
    void adminSettings_update_optimisticLockConflict_shouldFailWith409() throws Exception {
        UpdateSettingRequest conflictReq = new UpdateSettingRequest(
                "90",
                999L, // Wrong expected version
                "Stale update"
        );

        mockMvc.perform(put("/api/v1/admin/settings/retention.video_days")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(conflictReq)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BIZ-001"));
    }

    @Test
    @DisplayName("ADM-002: Super Admin CRUD lifecycle for reference lookup table with cache invalidation and audit")
    void adminLookups_crudLifecycle_shouldSucceed_evictCache_andAudit() throws Exception {
        // 1. CREATE new lookup item (e.g. Italian subject)
        CreateLookupRequest createReq = new CreateLookupRequest(
                LookupCategory.SUBJECT,
                "ITALIAN",
                "اللغة الإيطالية",
                "Italian",
                120,
                true,
                "{\"elective\": true}"
        );

        MvcResult createResult = mockMvc.perform(post("/api/v1/admin/lookups")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createReq)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.code").value("ITALIAN"))
                .andExpect(jsonPath("$.data.nameAr").value("اللغة الإيطالية"))
                .andReturn();

        Map<?, ?> createdMap = objectMapper.readValue(createResult.getResponse().getContentAsString(), Map.class);
        Map<?, ?> createdData = (Map<?, ?>) createdMap.get("data");
        Long createdId = ((Number) createdData.get("id")).longValue();

        // 2. Verify immediate appearance in public lookups (cache was evicted on create)
        mockMvc.perform(get("/api/v1/public/lookups/SUBJECT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.code == 'ITALIAN')].nameAr").value("اللغة الإيطالية"));

        // 3. UPDATE lookup item
        UpdateLookupRequest updateReq = new UpdateLookupRequest(
                "اللغة الإيطالية (محدث)",
                "Italian Advanced",
                125,
                true,
                "{\"elective\": true, \"level\": \"A1\"}"
        );

        mockMvc.perform(put("/api/v1/admin/lookups/" + createdId)
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.nameAr").value("اللغة الإيطالية (محدث)"));

        // 4. Verify public lookup immediately reflects updated name (cache evicted on update)
        mockMvc.perform(get("/api/v1/public/lookups/SUBJECT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.code == 'ITALIAN')].nameAr").value("اللغة الإيطالية (محدث)"));

        // 5. DELETE lookup item
        mockMvc.perform(delete("/api/v1/admin/lookups/" + createdId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        // 6. Verify public lookup no longer contains the deleted item (cache evicted on delete)
        mockMvc.perform(get("/api/v1/public/lookups/SUBJECT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.code == 'ITALIAN')]").doesNotExist());

        // 7. Verify audit logs were written for create, update, and delete
        List<Map<String, Object>> logs = jdbcTemplate.queryForList(
                "SELECT * FROM audit_log WHERE entity_type = 'PLATFORM_LOOKUP' AND entity_id = ? ORDER BY id ASC",
                createdId.toString()
        );
        assertThat(logs).hasSize(3);
        assertThat(logs.get(0).get("action")).isEqualTo("PLATFORM_LOOKUP_CREATED");
        assertThat(logs.get(1).get("action")).isEqualTo("PLATFORM_LOOKUP_UPDATED");
        assertThat(logs.get(2).get("action")).isEqualTo("PLATFORM_LOOKUP_DELETED");
    }

    @Test
    @DisplayName("ADM-002: Creating a lookup with duplicate code in the same category should fail with 409 Conflict")
    void adminLookups_createDuplicateCode_shouldFailWith409() throws Exception {
        CreateLookupRequest duplicateReq = new CreateLookupRequest(
                LookupCategory.SUBJECT,
                "PHYSICS", // Already seeded in V016
                "فيزياء مكررة",
                "Physics Duplicate",
                999,
                true,
                "{}"
        );

        mockMvc.perform(post("/api/v1/admin/lookups")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(duplicateReq)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ADM-002"));
    }
}
