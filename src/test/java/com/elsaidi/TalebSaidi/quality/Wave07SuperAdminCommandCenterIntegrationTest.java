package com.elsaidi.TalebSaidi.quality;

import com.elsaidi.TalebSaidi.catalog.api.CreateCourseRequest;
import com.elsaidi.TalebSaidi.catalog.api.CreateLessonRequest;
import com.elsaidi.TalebSaidi.catalog.api.CreateSectionRequest;
import com.elsaidi.TalebSaidi.catalog.domain.CourseGradeLevel;
import com.elsaidi.TalebSaidi.catalog.domain.LessonDeliveryType;
import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.enrollment.api.CreateActivationCodeBatchRequest;
import com.elsaidi.TalebSaidi.identity.api.LoginRequest;
import com.elsaidi.TalebSaidi.identity.api.UserAccountView;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.teacherspace.api.CreateTeacherSpaceRequest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Repair Wave 07 comprehensive acceptance verification suite (PROMPT 07 — ISS-01):
 * <ol>
 *   <li>Strict RBAC: STUDENT, TEACHER, MODERATOR, SUPPORT receive 403 on every new /api/v1/admin/** endpoint.</li>
 *   <li>Executive + Ops Dashboard KPIs match exact PostgreSQL 18.6 ground-truth SQL counts.</li>
 *   <li>User Governance: masked PII, guarded SUPPORT/SUPER_ADMIN provisioning, suspend/activate/unlock, and
 *       last active SUPER_ADMIN protection (409 ADM-005).</li>
 *   <li>Teacher Oversight: live consumption (usedStudents/usedStaff/usedVideoAssets/usedVideoMinutes) vs configured limits.</li>
 *   <li>Global Course Oversight: emergency suspend hides immediately without archiving/deleting, notifies teacher,
 *       blocks teacher republish (403 ADM-007), and Super Admin restore brings it back.</li>
 *   <li>Enrollments & Activation Codes: batch stats expose zero raw codes, hash-only inspection never leaks raw code
 *       or sibling codes, exceptional grant preserves teacher tenant ownership, exceptional revoke audits & revokes.</li>
 *   <li>Broadcast & System Banner: audience preview, non-blocking async delivery, Idempotency-Key deduplication,
 *       public banners endpoint, and immediate banner takedown on cancel.</li>
 *   <li>Media Monitor: status counts & stale detection, honest VideoProvider reconciliation (never fabricates READY).</li>
 *   <li>Audit Center & Lookups: DB trigger blocks audit_log UPDATE/DELETE, CSV export masks PII & audits itself
 *       (AUDIT_LOG_EXPORTED), and deleting an in-use lookup fails with 409 ADM-006 while editing/deactivating succeeds.</li>
 * </ol>
 */
@SpringBootTest
@EnabledIf("com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer#isAvailable")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class Wave07SuperAdminCommandCenterIntegrationTest {

    private static Postgres18TestServer postgres;

    @BeforeAll
    static void startPostgres() throws Exception {
        fixtureReady = false;
        postgres = Postgres18TestServer.start();
    }

    @AfterAll
    static void stopPostgres() {
        fixtureReady = false;
        if (postgres != null) {
            postgres.close();
        }
    }

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> postgres.getJdbcUrl());
        registry.add("spring.datasource.username", () -> postgres.getUsername());
        registry.add("spring.datasource.password", () -> postgres.getPassword());
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("app.security.jwt-secret", () -> "wave07-super-admin-command-center-jwt-secret-key-2026-taleb-saidi");
        registry.add("app.security.activation-code-hmac-secret", () -> "wave07-activation-code-hmac-secret-key-2026");
        registry.add("app.security.cookie-secure", () -> "false");
        registry.add("app.security.rate-limit.enabled", () -> "false");
        registry.add("app.media.provider", () -> "dev-stub");
    }

    @Autowired private WebApplicationContext wac;
    @Autowired private UserLifecycleService userLifecycleService;
    @Autowired private PasswordHashService passwordHashService;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private RateLimitStore rateLimitStore;

    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
    private MockMvc mockMvc;

    private static boolean fixtureReady = false;
    private static UUID adminId;
    private static UUID teacherId;
    private static UUID moderatorId;
    private static UUID supportId;
    private static UUID student1Id;
    private static UUID student2Id;

    private static String adminJwt;
    private static String teacherJwt;
    private static String moderatorJwt;
    private static String supportJwt;
    private static String student1Jwt;

    private static UUID courseId;
    private static UUID lessonId;
    private static UUID batchId;
    private static String generatedRawCode1;
    private static String generatedRawCode2;
    private static UUID staleVideoAssetId;

    @BeforeEach
    void setupFixture() throws Exception {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(wac).apply(springSecurity()).build();
        rateLimitStore.resetLocalCounters();
        if (fixtureReady) {
            return;
        }

        // Seed core identities
        UserAccountView admin = userLifecycleService.createAccount(
                "01090000001", "admin-w7@saidi.eg", passwordHashService.hash("AdminPass#2026"),
                "المدير الأعلى الأول", UserRole.SUPER_ADMIN, true);
        adminId = admin.id();
        adminJwt = login("01090000001", "AdminPass#2026", "dev-admin-w7");

        UserAccountView support = userLifecycleService.createAccount(
                "01090000002", "support-w7@saidi.eg", passwordHashService.hash("SupportPass#2026"),
                "موظف دعم فني", UserRole.SUPPORT, true);
        supportId = support.id();
        supportJwt = login("01090000002", "SupportPass#2026", "dev-support-w7");

        UserAccountView student1 = userLifecycleService.createAccount(
                "01090000003", "student1-w7@saidi.eg", passwordHashService.hash("StudentPass#2026"),
                "طالب أول صعيدي", UserRole.STUDENT, true);
        student1Id = student1.id();
        jdbcTemplate.update(
                "INSERT INTO student_profiles (user_id, grade_level, governorate, parent_phone) VALUES (?, 'SEC_3', 'ASYUT', '01090000099')",
                student1Id);
        student1Jwt = login("01090000003", "StudentPass#2026", "dev-student1-w7");

        UserAccountView student2 = userLifecycleService.createAccount(
                "01090000004", "student2-w7@saidi.eg", passwordHashService.hash("StudentPass#2026"),
                "طالب ثاني صعيدي", UserRole.STUDENT, true);
        student2Id = student2.id();
        jdbcTemplate.update(
                "INSERT INTO student_profiles (user_id, grade_level, governorate, parent_phone) VALUES (?, 'SEC_2', 'SOHAG', '01090000098')",
                student2Id);

        // Create teacher + provision TeacherSpace via Admin API
        UserAccountView teacher = userLifecycleService.createAccount(
                "01090000005", "teacher-w7@saidi.eg", passwordHashService.hash("TeacherPass#2026"),
                "الأستاذ محمود الكيمياء", UserRole.TEACHER, true);
        teacherId = teacher.id();
        CreateTeacherSpaceRequest spaceReq = new CreateTeacherSpaceRequest(
                teacherId, "الأستاذ محمود الكيمياء", "ustaz-mahmoud-w7", "الكيمياء",
                "خبرة طويلة في الكيمياء للثانوية العامة", 250, 5, 50, 1200);
        mockMvc.perform(post("/api/v1/admin/teachers")
                        .header("Authorization", "Bearer " + adminJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(spaceReq)))
                .andExpect(status().isCreated());
        teacherJwt = login("01090000005", "TeacherPass#2026", "dev-teacher-w7");

        // Create and attach a moderator under teacher
        UserAccountView mod = userLifecycleService.createAccount(
                "01090000006", "mod-w7@saidi.eg", passwordHashService.hash("ModPass#2026"),
                "معاون الكيمياء", UserRole.MODERATOR, true);
        moderatorId = mod.id();
        mockMvc.perform(post("/api/v1/teacher/staff")
                        .header("Authorization", "Bearer " + teacherJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"staffUserId\":\"" + moderatorId + "\"}"))
                .andExpect(status().isCreated());
        mockMvc.perform(put("/api/v1/teacher/staff/" + moderatorId + "/permissions")
                        .header("Authorization", "Bearer " + teacherJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"permissions\":[\"CONTENT_WRITE\",\"STUDENTS_VIEW\"]}"))
                .andExpect(status().isOk());
        moderatorJwt = login("01090000006", "ModPass#2026", "dev-mod-w7");

        // Create + Direct Publish a course with section & lesson
        CreateCourseRequest courseReq = new CreateCourseRequest(
                "مراجعة الكيمياء العضوية", "organic-chem-w7", "شرح شامل للثانوية العامة",
                CourseGradeLevel.SEC_3, null, 25000, "EGP");
        MvcResult courseRes = mockMvc.perform(post("/api/v1/teacher/courses")
                        .header("Authorization", "Bearer " + teacherJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(courseReq)))
                .andExpect(status().isCreated())
                .andReturn();
        courseId = UUID.fromString(objectMapper.readTree(courseRes.getResponse().getContentAsString())
                .path("data").path("id").asText());

        MvcResult sectionRes = mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/sections")
                        .header("Authorization", "Bearer " + teacherJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateSectionRequest("الباب الأول", 0))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID sectionId = UUID.fromString(objectMapper.readTree(sectionRes.getResponse().getContentAsString())
                .path("data").path("id").asText());

        MvcResult lessonRes = mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/sections/" + sectionId + "/lessons")
                        .header("Authorization", "Bearer " + teacherJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateLessonRequest(
                                "الدرس الأول: الألكانات", "شرح تفصيلي للألكانات", 0, false, null, null,
                                LessonDeliveryType.READING, "محتوى نصي تفصيلي لشرح الألكانات في الكيمياء العضوية", null))))
                .andExpect(status().isCreated())
                .andReturn();
        lessonId = UUID.fromString(objectMapper.readTree(lessonRes.getResponse().getContentAsString())
                .path("data").path("id").asText());

        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/direct-publish")
                        .header("Authorization", "Bearer " + teacherJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"نشر مباشر لاختبار الموجة السابعة\"}"))
                .andExpect(status().isOk());

        // Generate activation code batch of 3 codes
        CreateActivationCodeBatchRequest batchReq = new CreateActivationCodeBatchRequest(
                courseId, 3, Instant.now().plus(30, ChronoUnit.DAYS), "دفعة اختبار الموجة 7");
        MvcResult batchRes = mockMvc.perform(post("/api/v1/teacher/activation-batches")
                        .header("Authorization", "Bearer " + teacherJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(batchReq)))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode batchData = objectMapper.readTree(batchRes.getResponse().getContentAsString()).path("data");
        batchId = UUID.fromString(batchData.path("id").asText());
        generatedRawCode1 = batchData.path("codes").get(0).asText();
        generatedRawCode2 = batchData.path("codes").get(1).asText();

        // Redeem first code by student1
        mockMvc.perform(post("/api/v1/student/activation-codes/redeem")
                        .header("Authorization", "Bearer " + student1Jwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + generatedRawCode1 + "\"}"))
                .andExpect(status().isOk());

        // Seed a stale PROCESSING video asset (> 45 mins old) + a READY video asset
        staleVideoAssetId = UUID.randomUUID();
        Timestamp fiftyMinsAgo = Timestamp.from(Instant.now().minus(50, ChronoUnit.MINUTES));
        jdbcTemplate.update("""
                INSERT INTO video_assets (id, teacher_id, provider, provider_video_id, title, duration_sec, status, uploaded_by, created_at, updated_at)
                VALUES (?, ?, 'dev-stub', ?, 'فيديو عالق قيد المعالجة', 600, 'PROCESSING', ?, ?, ?)
                """, staleVideoAssetId, teacherId, "stale-vid-" + staleVideoAssetId, teacherId, fiftyMinsAgo, fiftyMinsAgo);
        UUID readyVidId = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO video_assets (id, teacher_id, provider, provider_video_id, title, duration_sec, status, uploaded_by, created_at, updated_at)
                VALUES (?, ?, 'dev-stub', ?, 'فيديو جاهز للبث', 900, 'READY', ?, now(), now())
                """, readyVidId, teacherId, "ready-vid-" + readyVidId, teacherId);

        fixtureReady = true;
    }

    private String login(String phone, String password, String deviceFp) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Device-Fingerprint", deviceFp)
                        .header("X-Device-Label", "Wave07-Test-Client")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(phone, password))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString())
                .path("data").path("accessToken").path("accessToken").asText();
    }

    @Test
    @Order(1)
    @DisplayName("1. RBAC Isolation: Non-SUPER_ADMIN roles receive 403 on all new /api/v1/admin/** endpoints")
    void nonSuperAdminRolesReceive403AcrossCommandCenter() throws Exception {
        List<String> nonAdminTokens = List.of(student1Jwt, teacherJwt, moderatorJwt, supportJwt);
        List<String> getEndpoints = List.of(
                "/api/v1/admin/overview",
                "/api/v1/admin/users",
                "/api/v1/admin/courses",
                "/api/v1/admin/activation-codes/batches",
                "/api/v1/admin/enrollments",
                "/api/v1/admin/broadcasts",
                "/api/v1/admin/media/summary",
                "/api/v1/admin/media/videos",
                "/api/v1/admin/audit-logs/export"
        );
        for (String jwt : nonAdminTokens) {
            for (String endpoint : getEndpoints) {
                mockMvc.perform(get(endpoint).header("Authorization", "Bearer " + jwt))
                        .andExpect(status().isForbidden());
            }
            mockMvc.perform(post("/api/v1/admin/users/privileged")
                            .header("Authorization", "Bearer " + jwt)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{}"))
                    .andExpect(status().isForbidden());
            mockMvc.perform(post("/api/v1/admin/courses/" + courseId + "/emergency-suspend")
                            .header("Authorization", "Bearer " + jwt)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"reason\":\"unauthorized attempt\"}"))
                    .andExpect(status().isForbidden());
            mockMvc.perform(post("/api/v1/admin/activation-codes/inspect")
                            .header("Authorization", "Bearer " + jwt)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"rawCode\":\"TS-1234-5678\",\"reason\":\"unauthorized attempt\"}"))
                    .andExpect(status().isForbidden());
            mockMvc.perform(post("/api/v1/admin/broadcasts/preview")
                            .header("Authorization", "Bearer " + jwt)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"audienceType\":\"ALL_USERS\"}"))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    @Order(2)
    @DisplayName("2. Executive + Ops Dashboard KPIs match exact SQL ground-truth counts")
    void executiveOverviewMatchesSqlGroundTruth() throws Exception {
        long dbTotalUsers = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM users", Long.class);
        long dbActiveStudents = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM users WHERE role = 'STUDENT' AND status = 'ACTIVE'", Long.class);
        long dbActiveTeachers = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM users WHERE role = 'TEACHER' AND status = 'ACTIVE'", Long.class);
        long dbPublishedCourses = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM courses WHERE status = 'PUBLISHED' AND admin_suspended_at IS NULL", Long.class);
        long dbActiveEnrollments = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM enrollments WHERE status = 'ACTIVE'", Long.class);
        long dbCodesTotal = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM activation_codes", Long.class);
        long dbCodesRedeemed = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM activation_codes WHERE status = 'USED'", Long.class);
        long dbMediaProcessing = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM video_assets WHERE status = 'PROCESSING'", Long.class);
        long dbMediaReady = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM video_assets WHERE status = 'READY'", Long.class);

        mockMvc.perform(get("/api/v1/admin/overview")
                        .param("periodDays", "30")
                        .param("refresh", "true")
                        .header("Authorization", "Bearer " + adminJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.periodDays").value(30))
                .andExpect(jsonPath("$.data.businessKpis.totalUsers").value(dbTotalUsers))
                .andExpect(jsonPath("$.data.businessKpis.activeStudents").value(dbActiveStudents))
                .andExpect(jsonPath("$.data.businessKpis.activeTeachers").value(dbActiveTeachers))
                .andExpect(jsonPath("$.data.businessKpis.publishedCourses").value(dbPublishedCourses))
                .andExpect(jsonPath("$.data.businessKpis.activeEnrollments").value(dbActiveEnrollments))
                .andExpect(jsonPath("$.data.businessKpis.activationCodesTotal").value(dbCodesTotal))
                .andExpect(jsonPath("$.data.businessKpis.activationCodesRedeemed").value(dbCodesRedeemed))
                .andExpect(jsonPath("$.data.mediaKpis.processingCount").value(dbMediaProcessing))
                .andExpect(jsonPath("$.data.mediaKpis.readyCount").value(dbMediaReady))
                .andExpect(jsonPath("$.data.mediaKpis.stalePendingCount").value(1))
                .andExpect(jsonPath("$.data.kpiDefinitions").isArray())
                .andExpect(jsonPath("$.data.opsHealth.status").isNotEmpty());
    }

    @Test
    @Order(3)
    @DisplayName("3. User Governance: masked PII, guarded SUPPORT/SUPER_ADMIN provisioning & last SUPER_ADMIN protection (409 ADM-005)")
    void userGovernanceAndLastSuperAdminProtection() throws Exception {
        // List all roles with masked PII (never expose raw phone)
        MvcResult listRes = mockMvc.perform(get("/api/v1/admin/users")
                        .header("Authorization", "Bearer " + adminJwt))
                .andExpect(status().isOk())
                .andReturn();
        String listJson = listRes.getResponse().getContentAsString();
        assertThat(listJson).doesNotContain("01090000001");
        assertThat(listJson).doesNotContain("01090000003");
        assertThat(listJson).contains("+20****");

        // Suspend any other pre-seeded active SUPER_ADMIN so adminId is strictly the last active SUPER_ADMIN
        List<UUID> otherAdmins = jdbcTemplate.queryForList(
                "SELECT id FROM users WHERE role = 'SUPER_ADMIN' AND status = 'ACTIVE' AND id <> ?",
                UUID.class, adminId);
        for (UUID otherAdmin : otherAdmins) {
            mockMvc.perform(patch("/api/v1/admin/users/" + otherAdmin + "/suspend")
                            .header("Authorization", "Bearer " + adminJwt)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"reason\":\"تحضير اختبار حماية آخر مدير أعلى نشط\"}"))
                    .andExpect(status().isOk());
        }

        // Reject suspending the ONLY active SUPER_ADMIN (409 ADM-005)
        mockMvc.perform(patch("/api/v1/admin/users/" + adminId + "/suspend")
                        .header("Authorization", "Bearer " + adminJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"محاولة إيقاف آخر مدير أعلى نشط\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ADM-005"));

        // Reject creating privileged user without confirmElevatedCreation=true
        mockMvc.perform(post("/api/v1/admin/users/privileged")
                        .header("Authorization", "Bearer " + adminJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "مدير احتياطي",
                                  "phone": "01090000020",
                                  "email": "backup-admin@saidi.eg",
                                  "password": "BackupAdmin#2026",
                                  "role": "SUPER_ADMIN",
                                  "confirmElevatedCreation": false,
                                  "reason": "تعيين مدير أعلى احتياطي للطارئ"
                                }
                                """))
                .andExpect(status().isBadRequest());

        // Create second SUPER_ADMIN with explicit confirmation & reason
        MvcResult createdAdminRes = mockMvc.perform(post("/api/v1/admin/users/privileged")
                        .header("Authorization", "Bearer " + adminJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "مدير أعلى ثانٍ",
                                  "phone": "01090000020",
                                  "email": "second-admin@saidi.eg",
                                  "password": "SecondAdmin#2026",
                                  "role": "SUPER_ADMIN",
                                  "confirmElevatedCreation": true,
                                  "reason": "تعيين مدير أعلى ثانٍ لتغطية المناوبات"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.role").value("SUPER_ADMIN"))
                .andReturn();
        UUID secondAdminId = UUID.fromString(objectMapper.readTree(createdAdminRes.getResponse().getContentAsString())
                .path("data").path("userId").asText());

        // Suspending second SUPER_ADMIN succeeds while first remains active
        mockMvc.perform(patch("/api/v1/admin/users/" + secondAdminId + "/suspend")
                        .header("Authorization", "Bearer " + adminJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"انتهاء فترة التكليف المؤقت للمدير الثاني\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SUSPENDED"));

        // Now first SUPER_ADMIN is again the last active one -> still protected with 409 ADM-005
        mockMvc.perform(patch("/api/v1/admin/users/" + adminId + "/suspend")
                        .header("Authorization", "Bearer " + adminJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"محاولة إيقاف بعد تعليق الثاني\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ADM-005"));

        // Suspend & reactivate SUPPORT user with audit
        mockMvc.perform(patch("/api/v1/admin/users/" + supportId + "/suspend")
                        .header("Authorization", "Bearer " + adminJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"إيقاف مؤقت لحساب الدعم أثناء التدقيق\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SUSPENDED"));

        mockMvc.perform(patch("/api/v1/admin/users/" + supportId + "/activate")
                        .header("Authorization", "Bearer " + adminJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"انتهاء التدقيق وإعادة التفعيل\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));
    }

    @Test
    @Order(4)
    @DisplayName("4. Teacher Oversight exposes live consumption vs configured quota limits")
    void teacherOversightShowsLiveUsageVsLimits() throws Exception {
        mockMvc.perform(get("/api/v1/admin/teachers")
                        .param("query", "ustaz-mahmoud-w7")
                        .header("Authorization", "Bearer " + adminJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].slug").value("ustaz-mahmoud-w7"))
                .andExpect(jsonPath("$.data.items[0].maxStudents").value(250))
                .andExpect(jsonPath("$.data.items[0].usedStudents").value(1))
                .andExpect(jsonPath("$.data.items[0].usedStaff").value(1))
                .andExpect(jsonPath("$.data.items[0].usedVideoAssets").value(2))
                .andExpect(jsonPath("$.data.items[0].usedVideoMinutes").value(25));
    }

    @Test
    @Order(5)
    @DisplayName("5. Global Course Oversight: Emergency suspend hides immediately, notifies teacher, blocks republish (403 ADM-007), preserves data & restores")
    void courseEmergencySuspendAndRestorePreservesData() throws Exception {
        // Publicly visible before emergency suspend
        mockMvc.perform(get("/api/v1/courses/" + courseId))
                .andExpect(status().isOk());

        long teacherNotifsBefore = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM notifications WHERE user_id = ?", Long.class, teacherId);

        // Emergency suspend by Super Admin
        mockMvc.perform(post("/api/v1/admin/courses/" + courseId + "/emergency-suspend")
                        .header("Authorization", "Bearer " + adminJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"مراجعة طارئة لمحتوى المقرر بناءً على بلاغ رسمي\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PUBLISHED"))
                .andExpect(jsonPath("$.data.adminSuspended").value(true))
                .andExpect(jsonPath("$.data.lessonsCount").value(1))
                .andExpect(jsonPath("$.data.activeEnrollmentsCount").value(1));

        // Immediately hidden from public storefront (404) & student learning curriculum
        mockMvc.perform(get("/api/v1/courses/" + courseId))
                .andExpect(status().isNotFound());

        // Teacher CANNOT bypass suspension via direct-publish -> 403 ADM-007
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/direct-publish")
                        .header("Authorization", "Bearer " + teacherJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"محاولة إعادة نشر\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ADM-007"));

        // Data integrity: course status is STILL PUBLISHED (not ARCHIVED), lessons & enrollments untouched
        String dbStatus = jdbcTemplate.queryForObject("SELECT status FROM courses WHERE id = ?", String.class, courseId);
        long dbLessons = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM lessons WHERE id = ?", Long.class, lessonId);
        long dbEnrollments = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM enrollments WHERE course_id = ? AND status = 'ACTIVE'", Long.class, courseId);
        assertThat(dbStatus).isEqualTo("PUBLISHED");
        assertThat(dbLessons).isEqualTo(1L);
        assertThat(dbEnrollments).isEqualTo(1L);

        // Owning teacher received notification
        long teacherNotifsAfter = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM notifications WHERE user_id = ?", Long.class, teacherId);
        assertThat(teacherNotifsAfter).isGreaterThan(teacherNotifsBefore);

        // Super Admin lifts emergency suspension -> visible publicly again!
        mockMvc.perform(post("/api/v1/admin/courses/" + courseId + "/restore-suspension")
                        .header("Authorization", "Bearer " + adminJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"تمت المراجعة وثبتت سلامة المحتوى\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.adminSuspended").value(false));

        mockMvc.perform(get("/api/v1/courses/" + courseId))
                .andExpect(status().isOk());
    }

    @Test
    @Order(6)
    @DisplayName("6. Enrollments & Activation Codes: zero raw codes in batches, safe HMAC inspect, exceptional grant/revoke")
    void enrollmentsAndSafeHashOnlyCodeInspection() throws Exception {
        // Batches summary exposes ZERO raw codes
        MvcResult batchesRes = mockMvc.perform(get("/api/v1/admin/activation-codes/batches")
                        .param("courseId", courseId.toString())
                        .header("Authorization", "Bearer " + adminJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].quantity").value(3))
                .andExpect(jsonPath("$.data.items[0].redeemedCount").value(1))
                .andExpect(jsonPath("$.data.items[0].unusedCount").value(2))
                .andReturn();
        String batchesJson = batchesRes.getResponse().getContentAsString();
        assertThat(batchesJson).doesNotContain(generatedRawCode1);
        assertThat(batchesJson).doesNotContain(generatedRawCode2);

        // Safe hash-only code inspection NEVER echoes raw code or sibling codes
        MvcResult inspectRes = mockMvc.perform(post("/api/v1/admin/activation-codes/inspect")
                        .header("Authorization", "Bearer " + adminJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "rawCode", generatedRawCode1,
                                "reason", "التحقق من تفعيل كود بناءً على شكوى طالب"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.found").value(true))
                .andExpect(jsonPath("$.data.status").value("USED"))
                .andExpect(jsonPath("$.data.batchId").value(batchId.toString()))
                .andExpect(jsonPath("$.data.courseId").value(courseId.toString()))
                .andReturn();
        String inspectJson = inspectRes.getResponse().getContentAsString();
        assertThat(inspectJson).doesNotContain(generatedRawCode1);
        assertThat(inspectJson).doesNotContain(generatedRawCode2);
        String prefix = objectMapper.readTree(inspectJson).path("data").path("hashFingerprintPrefix").asText();
        assertThat(prefix).hasSizeLessThanOrEqualTo(12);

        // Exceptional enrollment grant for student2 preserves teacher ownership
        MvcResult grantRes = mockMvc.perform(post("/api/v1/admin/enrollments/exceptional-grant")
                        .header("Authorization", "Bearer " + adminJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "studentId", student2Id.toString(),
                                "courseId", courseId.toString(),
                                "reason", "منحة استثنائية للطالب المتفوق بقرار إداري"
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.teacherId").value(teacherId.toString()))
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andReturn();
        UUID grantedEnrollmentId = UUID.fromString(objectMapper.readTree(grantRes.getResponse().getContentAsString())
                .path("data").path("enrollmentId").asText());

        // Exceptional enrollment revoke
        mockMvc.perform(post("/api/v1/admin/enrollments/" + grantedEnrollmentId + "/exceptional-revoke")
                        .header("Authorization", "Bearer " + adminJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"سحب المنحة الاستثنائية بناءً على طلب المراجعة\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("REVOKED"));
    }

    @Test
    @Order(7)
    @DisplayName("7. Broadcast & System Banner: preview, async non-blocking delivery, Idempotency-Key dedup, public banners & cancel")
    void broadcastAsyncDeliveryIdempotencyAndPublicBanners() throws Exception {
        long expectedStudents = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM users WHERE status = 'ACTIVE' AND role = 'STUDENT'", Long.class);

        // Preview audience count for ALL_STUDENTS matches exact DB count
        mockMvc.perform(post("/api/v1/admin/broadcasts/preview")
                        .header("Authorization", "Bearer " + adminJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"audienceType\":\"ALL_STUDENTS\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.recipientCount").value(expectedStudents));

        String idemKey = "wave07-bcast-idem-" + UUID.randomUUID();
        String createBody = """
                {
                  "title": "تنبيه صيانة مجدولة للدار",
                  "body": "ستتوقف المنصة لمدة ١٥ دقيقة منتصف الليل للتحديث.",
                  "audienceType": "ALL_STUDENTS",
                  "showAsBanner": true,
                  "bannerSeverity": "WARNING",
                  "reason": "إبلاغ الطلاب بموعد الصيانة المجدولة"
                }
                """;

        MvcResult createRes = mockMvc.perform(post("/api/v1/admin/broadcasts")
                        .header("Authorization", "Bearer " + adminJwt)
                        .header("Idempotency-Key", idemKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.idempotentReplay").value(false))
                .andExpect(jsonPath("$.data.estimatedRecipients").value(expectedStudents))
                .andReturn();
        UUID broadcastId = UUID.fromString(objectMapper.readTree(createRes.getResponse().getContentAsString())
                .path("data").path("id").asText());

        // Wait up to 5s for background virtual thread delivery to complete
        long deadline = System.currentTimeMillis() + 5000;
        String finalStatus = "QUEUED";
        int delivered = 0;
        while (System.currentTimeMillis() < deadline) {
            MvcResult poll = mockMvc.perform(get("/api/v1/admin/broadcasts/" + broadcastId)
                            .header("Authorization", "Bearer " + adminJwt))
                    .andExpect(status().isOk())
                    .andReturn();
            JsonNode d = objectMapper.readTree(poll.getResponse().getContentAsString()).path("data");
            finalStatus = d.path("status").asText();
            delivered = d.path("deliveredCount").asInt();
            if ("COMPLETED".equals(finalStatus)) {
                break;
            }
            Thread.sleep(100);
        }
        assertThat(finalStatus).isEqualTo("COMPLETED");
        assertThat((long) delivered).isEqualTo(expectedStudents);

        long notifCountAfterFirst = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM notifications WHERE type = 'SYSTEM_ANNOUNCEMENT' AND title = 'تنبيه صيانة مجدولة للدار'",
                Long.class);
        assertThat(notifCountAfterFirst).isEqualTo(expectedStudents);

        // Public banners endpoint surfaces active banner without authentication
        mockMvc.perform(get("/api/v1/public/banners"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(broadcastId.toString()))
                .andExpect(jsonPath("$.data[0].severity").value("WARNING"));

        // Duplicate send with SAME Idempotency-Key returns 200 idempotentReplay=true & ZERO duplicate notifications
        mockMvc.perform(post("/api/v1/admin/broadcasts")
                        .header("Authorization", "Bearer " + adminJwt)
                        .header("Idempotency-Key", idemKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(broadcastId.toString()))
                .andExpect(jsonPath("$.data.idempotentReplay").value(true));

        long notifCountAfterReplay = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM notifications WHERE type = 'SYSTEM_ANNOUNCEMENT' AND title = 'تنبيه صيانة مجدولة للدار'",
                Long.class);
        assertThat(notifCountAfterReplay).isEqualTo(expectedStudents);

        // Cancel broadcast immediately removes banner from /api/v1/public/banners
        mockMvc.perform(post("/api/v1/admin/broadcasts/" + broadcastId + "/cancel")
                        .header("Authorization", "Bearer " + adminJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"انتهاء الصيانة مبكرًا وإزالة اللافتة\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"));

        MvcResult bannersAfterCancel = mockMvc.perform(get("/api/v1/public/banners"))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(bannersAfterCancel.getResponse().getContentAsString()).doesNotContain(broadcastId.toString());
    }

    @Test
    @Order(8)
    @DisplayName("8. Media Monitor detects stale processing video and reconciles honestly without fabricating READY")
    void mediaMonitorAndHonestReconciliation() throws Exception {
        mockMvc.perform(get("/api/v1/admin/media/videos")
                        .param("staleOnly", "true")
                        .param("q", "فيديو عالق")
                        .header("Authorization", "Bearer " + adminJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].assetId").value(staleVideoAssetId.toString()))
                .andExpect(jsonPath("$.data.items[0].stale").value(true));

        // Trigger guarded reconciliation (dev-stub provider does not fabricate READY for unknown/non-ready video)
        MvcResult recRes = mockMvc.perform(post("/api/v1/admin/media/videos/" + staleVideoAssetId + "/reconcile")
                        .header("Authorization", "Bearer " + adminJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"فحص فيديو عالق لأكثر من ٤٥ دقيقة\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String statusAfter = objectMapper.readTree(recRes.getResponse().getContentAsString())
                .path("data").path("status").asText();
        assertThat(statusAfter).isNotEqualTo("READY");

        long auditCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE action = 'ADMIN_MEDIA_RECONCILE_TRIGGERED' AND entity_id = ?",
                Long.class, staleVideoAssetId.toString());
        assertThat(auditCount).isGreaterThanOrEqualTo(1L);
    }

    @Test
    @Order(9)
    @DisplayName("9. Audit Center append-only trigger, PII-masked CSV export & in-use lookup delete protection (409 ADM-006)")
    void auditAppendOnlyMaskedCsvAndLookupInUseGuard() throws Exception {
        // 9a. PostgreSQL append-only trigger rejects UPDATE and DELETE on audit_log
        Long anyAuditId = jdbcTemplate.queryForObject("SELECT id FROM audit_log ORDER BY id DESC LIMIT 1", Long.class);
        assertThat(anyAuditId).isNotNull();
        assertThatThrownBy(() -> jdbcTemplate.update("UPDATE audit_log SET action = 'TAMPERED' WHERE id = ?", anyAuditId))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbcTemplate.update("DELETE FROM audit_log WHERE id = ?", anyAuditId))
                .isInstanceOf(DataAccessException.class);

        // 9b. Export CSV masks PII (phones/emails/IPs) and audits AUDIT_LOG_EXPORTED
        MvcResult csvRes = mockMvc.perform(get("/api/v1/admin/audit-logs/export")
                        .header("Authorization", "Bearer " + adminJwt))
                .andExpect(status().isOk())
                .andReturn();
        String csvText = new String(csvRes.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
        assertThat(csvText).contains("id,created_at,actor_id,actor_role,action,entity_type,entity_id,masked_ip,masked_meta");
        assertThat(csvText).doesNotContain("01090000001");
        assertThat(csvText).doesNotContain("01090000003");

        long exportAuditCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE action = 'AUDIT_LOG_EXPORTED'", Long.class);
        assertThat(exportAuditCount).isGreaterThanOrEqualTo(1L);

        // 9c. Deleting an in-use lookup (GRADE_LEVEL SEC_3 referenced by course & student1) fails with 409 ADM-006
        Long sec3LookupId = jdbcTemplate.queryForObject(
                "SELECT id FROM platform_lookups WHERE category = 'GRADE_LEVEL' AND code = 'SEC_3'", Long.class);
        assertThat(sec3LookupId).isNotNull();
        mockMvc.perform(delete("/api/v1/admin/lookups/" + sec3LookupId)
                        .header("Authorization", "Bearer " + adminJwt))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ADM-006"));

        // Updating / editing the in-use lookup succeeds cleanly
        mockMvc.perform(put("/api/v1/admin/lookups/" + sec3LookupId)
                        .header("Authorization", "Bearer " + adminJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "nameAr": "الصف الثالث الثانوي (تالتة ثانوي)",
                                  "nameEn": "3rd Secondary",
                                  "sortOrder": 3,
                                  "active": true
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.nameAr").value("الصف الثالث الثانوي (تالتة ثانوي)"));
    }

    @Test
    @Order(10)
    @DisplayName("10. DEF-006 Regression: Concurrent parallel broadcast requests with identical Idempotency-Key yield 1x202 + N-1x200 replays and zero 5xx")
    void concurrentParallelBroadcastIdempotencyRaceReturnsZero5xx() throws Exception {
        int threads = 8;
        String sharedIdemKey = "wave07-race-idem-" + UUID.randomUUID();
        String createBody = """
                {
                  "title": "اختبار سباق التزامن للبث الإداري",
                  "body": "رسالة واحدة فقط يجب أن تُنشأ مهما تزامنت الطلبات.",
                  "audienceType": "ALL_TEACHERS",
                  "showAsBanner": false,
                  "bannerSeverity": "INFO",
                  "reason": "اختبار عدم تكرار البث تحت التزامن العالي"
                }
                """;

        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        AtomicInteger accepted202 = new AtomicInteger(0);
        AtomicInteger replay200 = new AtomicInteger(0);
        AtomicInteger serverErrors = new AtomicInteger(0);
        List<Future<?>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                go.await(10, TimeUnit.SECONDS);
                MvcResult res = mockMvc.perform(post("/api/v1/admin/broadcasts")
                                .header("Authorization", "Bearer " + adminJwt)
                                .header("Idempotency-Key", sharedIdemKey)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(createBody))
                        .andReturn();
                int sc = res.getResponse().getStatus();
                if (sc == 202) {
                    accepted202.incrementAndGet();
                } else if (sc == 200) {
                    replay200.incrementAndGet();
                } else if (sc >= 500) {
                    serverErrors.incrementAndGet();
                }
                return sc;
            }));
        }

        assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
        go.countDown();
        for (Future<?> f : futures) {
            f.get(20, TimeUnit.SECONDS);
        }
        pool.shutdownNow();

        assertThat(serverErrors.get()).isZero();
        assertThat(accepted202.get()).isEqualTo(1);
        assertThat(replay200.get()).isEqualTo(threads - 1);

        Long rowCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM admin_broadcasts WHERE idempotency_key = ?",
                Long.class, sharedIdemKey);
        assertThat(rowCount).isEqualTo(1L);
    }
}
