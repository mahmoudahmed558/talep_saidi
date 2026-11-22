package com.elsaidi.TalebSaidi.enrollment.api;

import com.elsaidi.TalebSaidi.catalog.api.CreateCourseRequest;
import com.elsaidi.TalebSaidi.catalog.api.CreateLessonRequest;
import com.elsaidi.TalebSaidi.catalog.api.CreateSectionRequest;
import com.elsaidi.TalebSaidi.catalog.domain.CourseGradeLevel;
import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.common.security.StaffPermission;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.enrollment.domain.Enrollment;
import com.elsaidi.TalebSaidi.enrollment.domain.EnrollmentSource;
import com.elsaidi.TalebSaidi.enrollment.infrastructure.EnrollmentRepository;
import com.elsaidi.TalebSaidi.identity.api.LoginRequest;
import com.elsaidi.TalebSaidi.identity.api.UserAccountView;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.GradeLevel;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.learning.api.LessonHeartbeatRequest;
import com.elsaidi.TalebSaidi.media.domain.VideoAsset;
import com.elsaidi.TalebSaidi.media.infrastructure.persistence.VideoAssetRepository;
import com.elsaidi.TalebSaidi.teacherspace.api.AddStaffRequest;
import com.elsaidi.TalebSaidi.teacherspace.api.CreateTeacherSpaceRequest;
import com.elsaidi.TalebSaidi.teacherspace.api.ModifyStaffPermissionsRequest;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@EnabledIf("isPostgres18Available")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@DisplayName("Teacher Student Subscription Lifecycle Management API Integration Tests (ENR-005)")
class TeacherEnrollmentManagementApiIntegrationTest {

    private static Postgres18TestServer postgres;

    @Autowired private WebApplicationContext webApplicationContext;
    @Autowired private UserLifecycleService userLifecycleService;
    @Autowired private PasswordHashService passwordHashService;
    @Autowired private RateLimitStore rateLimitStore;
    @Autowired private EnrollmentRepository enrollmentRepository;
    @Autowired private VideoAssetRepository videoAssetRepository;
    @Autowired private JdbcTemplate jdbcTemplate;

    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

    private static boolean fixtureReady = false;
    private static UUID teacherAId;
    private static String teacherAToken;
    private static UUID teacherBId;
    private static String teacherBToken;
    private static String moderatorWithPermToken;
    private static String moderatorNoPermToken;

    private static UUID student1Id;
    private static String student1Phone;
    private static UUID student2Id;
    private static String student2Token;
    private static UUID student3Id;
    private static String student3Phone;

    private static UUID courseA1Id;
    private static UUID lessonA1Id;
    private static UUID courseB1Id;

    static boolean isPostgres18Available() {
        return Postgres18TestServer.isAvailable();
    }

    @BeforeAll
    static void startPostgres() {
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
        if (postgres != null) {
            registry.add("spring.datasource.url", postgres::getJdbcUrl);
            registry.add("spring.datasource.username", postgres::getUsername);
            registry.add("spring.datasource.password", postgres::getPassword);
        }
    }

    @BeforeEach
    void setUp() throws Exception {
        rateLimitStore.resetLocalCounters();
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();

        if (!fixtureReady) {
            String pass = "Manage#Test2026";
            String hash = passwordHashService.hash(pass);
            String runId = String.format(java.util.Locale.ROOT, "%06d", Math.abs(UUID.randomUUID().hashCode() % 900000) + 100000);

            userLifecycleService.createAccount("010" + runId + "01", "mng-admin" + runId + "@test.com", hash, "Super Admin", UserRole.SUPER_ADMIN, true);
            String adminToken = loginAndGetToken("010" + runId + "01", pass);

            UserAccountView ta = userLifecycleService.createAccount("010" + runId + "02", "mng-ta" + runId + "@test.com", hash, "الأستاذ ياسر", UserRole.TEACHER, true);
            teacherAId = ta.id();
            teacherAToken = loginAndGetToken("010" + runId + "02", pass);

            UserAccountView tb = userLifecycleService.createAccount("010" + runId + "03", "mng-tb" + runId + "@test.com", hash, "الأستاذ هاني", UserRole.TEACHER, true);
            teacherBId = tb.id();
            teacherBToken = loginAndGetToken("010" + runId + "03", pass);

            UserAccountView modWithPerm = userLifecycleService.createAccount("010" + runId + "04", "mng-mod1" + runId + "@test.com", hash, "مساعد طلاب", UserRole.MODERATOR, true);
            UserAccountView modNoPerm = userLifecycleService.createAccount("010" + runId + "05", "mng-mod2" + runId + "@test.com", hash, "مساعد محتوى", UserRole.MODERATOR, true);

            mockMvc.perform(post("/api/v1/admin/teachers")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                    teacherAId, "مستر ياسر كيمياء", "yasser-chem-" + runId, "كيمياء", "نبذة", 5000, 10))))
                    .andExpect(status().isCreated());

            mockMvc.perform(post("/api/v1/admin/teachers")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                    teacherBId, "مستر هاني أحياء", "hany-bio-" + runId, "أحياء", "نبذة", 5000, 10))))
                    .andExpect(status().isCreated());

            // Assign moderators to Teacher A
            mockMvc.perform(post("/api/v1/teacher/staff")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new AddStaffRequest(modWithPerm.id()))))
                    .andExpect(status().isCreated());
            mockMvc.perform(post("/api/v1/teacher/staff/" + modWithPerm.id() + "/permissions/grant")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new ModifyStaffPermissionsRequest(Set.of(StaffPermission.STUDENTS_VIEW)))))
                    .andExpect(status().isOk());
            moderatorWithPermToken = loginAndGetToken("010" + runId + "04", pass);

            mockMvc.perform(post("/api/v1/teacher/staff")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new AddStaffRequest(modNoPerm.id()))))
                    .andExpect(status().isCreated());
            mockMvc.perform(post("/api/v1/teacher/staff/" + modNoPerm.id() + "/permissions/grant")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new ModifyStaffPermissionsRequest(Set.of(StaffPermission.CONTENT_WRITE)))))
                    .andExpect(status().isOk());
            moderatorNoPermToken = loginAndGetToken("010" + runId + "05", pass);

            // Students
            student1Phone = "010" + runId + "11";
            UserAccountView s1 = userLifecycleService.createStudentAccount(student1Phone, "mng-s1" + runId + "@test.com", hash, "يوسف الصعيدي", GradeLevel.SEC_3, "أسيوط", "01077771111", true);
            student1Id = s1.id();

            UserAccountView s2 = userLifecycleService.createStudentAccount("010" + runId + "12", "mng-s2" + runId + "@test.com", hash, "عمر الشاذلي", GradeLevel.SEC_3, "سوهاج", "01077772222", true);
            student2Id = s2.id();
            student2Token = loginAndGetToken("010" + runId + "12", pass);

            student3Phone = "010" + runId + "13";
            UserAccountView s3 = userLifecycleService.createStudentAccount(student3Phone, "mng-s3" + runId + "@test.com", hash, "خالد المنياوي", GradeLevel.SEC_3, "المنيا", "01077773333", true);
            student3Id = s3.id();

            // Teacher A Course + Section + READY Video Lesson (published)
            MvcResult caRes = mockMvc.perform(post("/api/v1/teacher/courses")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateCourseRequest(
                                    "كيمياء عضوية شاملة", "org-chem-enr005", "كورس الكيمياء", CourseGradeLevel.SEC_3, "covers/c1.jpg", 20000, "EGP"))))
                    .andExpect(status().isCreated())
                    .andReturn();
            courseA1Id = UUID.fromString(objectMapper.readTree(caRes.getResponse().getContentAsString()).path("data").path("id").asText());

            MvcResult secRes = mockMvc.perform(post("/api/v1/teacher/courses/" + courseA1Id + "/sections")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateSectionRequest("الباب الأول", 0))))
                    .andExpect(status().isCreated())
                    .andReturn();
            UUID sectionId = UUID.fromString(objectMapper.readTree(secRes.getResponse().getContentAsString()).path("data").path("id").asText());

            VideoAsset videoAsset = VideoAsset.createPendingUpload(
                    UUID.randomUUID(), teacherAId, "mock", "mock-enr005-" + runId, "درس 1", teacherAId);
            videoAsset.markReady(1200);
            videoAsset = videoAssetRepository.saveAndFlush(videoAsset);

            MvcResult lessonRes = mockMvc.perform(post("/api/v1/teacher/courses/" + courseA1Id + "/sections/" + sectionId + "/lessons")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateLessonRequest(
                                    "مقدمة الكيمياء العضوية", "شرح شامل", 0, false, 5, videoAsset.getId()))))
                    .andExpect(status().isCreated())
                    .andReturn();
            lessonA1Id = UUID.fromString(objectMapper.readTree(lessonRes.getResponse().getContentAsString()).path("data").path("id").asText());

            mockMvc.perform(post("/api/v1/teacher/courses/" + courseA1Id + "/lessons/" + lessonA1Id + "/submit").header("Authorization", "Bearer " + teacherAToken)).andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/teacher/courses/" + courseA1Id + "/lessons/" + lessonA1Id + "/approve").header("Authorization", "Bearer " + teacherAToken)).andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/teacher/courses/" + courseA1Id + "/lessons/" + lessonA1Id + "/publish").header("Authorization", "Bearer " + teacherAToken)).andExpect(status().isOk());

            mockMvc.perform(post("/api/v1/teacher/courses/" + courseA1Id + "/submit").header("Authorization", "Bearer " + teacherAToken)).andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/teacher/courses/" + courseA1Id + "/approve").header("Authorization", "Bearer " + teacherAToken)).andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/teacher/courses/" + courseA1Id + "/publish").header("Authorization", "Bearer " + teacherAToken)).andExpect(status().isOk());

            // Teacher B Course
            MvcResult cbRes = mockMvc.perform(post("/api/v1/teacher/courses")
                            .header("Authorization", "Bearer " + teacherBToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateCourseRequest(
                                    "أحياء الجينات", "bio-genes-enr005", "كورس الأحياء", CourseGradeLevel.SEC_3, "covers/c2.jpg", 18000, "EGP"))))
                    .andExpect(status().isCreated())
                    .andReturn();
            courseB1Id = UUID.fromString(objectMapper.readTree(cbRes.getResponse().getContentAsString()).path("data").path("id").asText());

            // Seed Student 1 in Course A1, and Student 3 ONLY in Teacher B's Course B1
            enrollmentRepository.saveAndFlush(Enrollment.createOpenEnded(student1Id, courseA1Id, EnrollmentSource.CODE));
            enrollmentRepository.saveAndFlush(Enrollment.createOpenEnded(student3Id, courseB1Id, EnrollmentSource.CODE));

            fixtureReady = true;
        }
    }

    @Test
    @Order(1)
    @DisplayName("ENR-005: Teacher-scoped search by Arabic name, Egyptian phone, courseId, and status isolates Tenant B completely & masks phones")
    void teacherScopedSearchEnforcesTenantIsolationAndMasksPii() throws Exception {
        // Search by Arabic name in Teacher A space -> finds Student 1 with masked phone
        mockMvc.perform(get("/api/v1/teacher/enrollments")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .queryParam("q", "يوسف"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].studentId").value(student1Id.toString()))
                .andExpect(jsonPath("$.data.items[0].courseTitle").value("كيمياء عضوية شاملة"))
                .andExpect(jsonPath("$.data.items[0].studentPhoneMasked", containsString("****")))
                .andExpect(jsonPath("$.data.items[0].studentPhoneMasked", not(containsString(student1Phone))));

        // Search by Egyptian phone number -> finds Student 1
        mockMvc.perform(get("/api/v1/teacher/enrollments")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .queryParam("q", student1Phone))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].studentId").value(student1Id.toString()));

        // Searching for Student 3 (enrolled ONLY in Teacher B's space) returns 0 results for Teacher A!
        mockMvc.perform(get("/api/v1/teacher/enrollments")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .queryParam("q", "المنياوي"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(0));
        mockMvc.perform(get("/api/v1/teacher/enrollments")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .queryParam("q", student3Phone))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(0));

        // Passing Teacher B's courseId to Teacher A's search is blocked with 403 SEC-003
        mockMvc.perform(get("/api/v1/teacher/enrollments")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .queryParam("courseId", courseB1Id.toString()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SEC-003"));

        // Moderator WITH STUDENTS_VIEW can search Teacher A's students, Moderator WITHOUT gets 403
        mockMvc.perform(get("/api/v1/teacher/enrollments")
                        .header("Authorization", "Bearer " + moderatorWithPermToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(1));

        mockMvc.perform(get("/api/v1/teacher/enrollments")
                        .header("Authorization", "Bearer " + moderatorNoPermToken))
                .andExpect(status().isForbidden());
    }

    @Test
    @Order(2)
    @DisplayName("ENR-005: Mandatory reason validation rejects blank/short reasons (400 GEN-002), non-student target (400 ENR-003), and moderator mutations (403)")
    void validationAndRbacGuardsRejectInvalidRequests() throws Exception {
        // Blank reason on manual enroll -> 400 GEN-002
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseA1Id + "/enrollments/manual")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"studentId\":\"" + student2Id + "\",\"reason\":\"  \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("GEN-002"));

        // Short reason (< 3 chars) on revoke -> 400 GEN-002
        mockMvc.perform(patch("/api/v1/teacher/courses/" + courseA1Id + "/enrollments/students/" + student1Id + "/revoke")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"ok\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("GEN-002"));

        // Cannot manually enroll a TEACHER account -> 400 ENR-003
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseA1Id + "/enrollments/manual")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ManualEnrollRequest(
                                teacherBId, Instant.now(), null, "محاولة منح غير طالب"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ENR-003"));

        // Moderator even with STUDENTS_VIEW cannot mutate enrollments (TEACHER only!)
        mockMvc.perform(patch("/api/v1/teacher/courses/" + courseA1Id + "/enrollments/students/" + student1Id + "/revoke")
                        .header("Authorization", "Bearer " + moderatorWithPermToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new EnrollmentActionRequest("محاولة سحب من مساعد"))))
                .andExpect(status().isForbidden());
    }

    @Test
    @Order(3)
    @DisplayName("ENR-005: Full lifecycle (grant -> suspend -> reactivate -> extend -> revoke -> access denied + code blocked -> re-grant) writes audit_log & student notifications")
    void fullSubscriptionLifecycleRevocationAccessBlockAuditAndNotifications() throws Exception {
        // 1. Manual Grant to Student 2
        MvcResult grantRes = mockMvc.perform(post("/api/v1/teacher/courses/" + courseA1Id + "/enrollments/manual")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ManualEnrollRequest(
                                student2Id,
                                Instant.now().minusSeconds(5),
                                Instant.now().plus(30, ChronoUnit.DAYS),
                                "اشتراك يدوي بعد الدفع في سنتر سوهاج"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.active").value(true))
                .andExpect(jsonPath("$.data.studentPhoneMasked", containsString("****")))
                .andExpect(jsonPath("$.data.statusReason").value("اشتراك يدوي بعد الدفع في سنتر سوهاج"))
                .andReturn();
        UUID enrollmentId = UUID.fromString(objectMapper.readTree(grantRes.getResponse().getContentAsString()).path("data").path("id").asText());

        // Student 2 CAN now access protected lesson details & video playback
        mockMvc.perform(get("/api/v1/student/courses/" + courseA1Id + "/lessons/" + lessonA1Id)
                        .header("Authorization", "Bearer " + student2Token))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/student/courses/" + courseA1Id + "/lessons/" + lessonA1Id + "/playback")
                        .header("Authorization", "Bearer " + student2Token))
                .andExpect(status().isOk());

        // 2. Suspend Student 2 with mandatory reason -> access blocked
        mockMvc.perform(patch("/api/v1/teacher/courses/" + courseA1Id + "/enrollments/students/" + student2Id + "/suspend")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new EnrollmentActionRequest("تعليق مؤقت لمراجعة قسط الشهر"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SUSPENDED"))
                .andExpect(jsonPath("$.data.active").value(false));

        mockMvc.perform(post("/api/v1/student/courses/" + courseA1Id + "/lessons/" + lessonA1Id + "/playback")
                        .header("Authorization", "Bearer " + student2Token))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("BIZ-004"));

        // 3. Reactivate Student 2 with mandatory reason -> access restored
        mockMvc.perform(patch("/api/v1/teacher/courses/" + courseA1Id + "/enrollments/students/" + student2Id + "/reactivate")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new EnrollmentActionRequest("تم سداد القسط وإعادة التفعيل"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.active").value(true));

        // 4. Extend Expiration with mandatory reason
        Instant extendedExpiry = Instant.now().plus(90, ChronoUnit.DAYS);
        mockMvc.perform(patch("/api/v1/teacher/courses/" + courseA1Id + "/enrollments/students/" + student2Id + "/expiration")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateEnrollmentExpirationRequest(
                                extendedExpiry, "تمديد شهرين للمراجعة النهائية"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.statusReason").value("تمديد شهرين للمراجعة النهائية"));

        // 5. REVOKE Student 2 permanently with mandatory reason
        mockMvc.perform(patch("/api/v1/teacher/courses/" + courseA1Id + "/enrollments/students/" + student2Id + "/revoke")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new EnrollmentActionRequest("سحب الاشتراك لمشاركة الحساب بالمخالفة للشروط"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("REVOKED"))
                .andExpect(jsonPath("$.data.active").value(false))
                .andExpect(jsonPath("$.data.statusReason").value("سحب الاشتراك لمشاركة الحساب بالمخالفة للشروط"));

        // 6. Access immediately blocked across ALL protected student endpoints (lesson, playback, heartbeat, watermark)
        mockMvc.perform(get("/api/v1/student/courses/" + courseA1Id + "/lessons/" + lessonA1Id)
                        .header("Authorization", "Bearer " + student2Token))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("BIZ-004"));

        mockMvc.perform(get("/api/v1/student/courses/" + courseA1Id + "/lessons/" + lessonA1Id + "/watermark")
                        .header("Authorization", "Bearer " + student2Token))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("BIZ-004"));

        mockMvc.perform(post("/api/v1/student/courses/" + courseA1Id + "/lessons/" + lessonA1Id + "/playback")
                        .header("Authorization", "Bearer " + student2Token))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("BIZ-004"));

        mockMvc.perform(post("/api/v1/student/courses/" + courseA1Id + "/lessons/" + lessonA1Id + "/heartbeat")
                        .header("Authorization", "Bearer " + student2Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LessonHeartbeatRequest(60, 30, false, Instant.now()))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("BIZ-004"));

        // Revoked student CANNOT bypass revocation using a fresh activation code!
        MvcResult batchRes = mockMvc.perform(post("/api/v1/teacher/activation-batches")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateActivationCodeBatchRequest(
                                courseA1Id, 1, Instant.now().plus(30, ChronoUnit.DAYS), "bypass test"))))
                .andExpect(status().isCreated())
                .andReturn();
        String freshCode = objectMapper.readTree(batchRes.getResponse().getContentAsString())
                .at("/data/codes/0").asText();

        mockMvc.perform(post("/api/v1/student/activation-codes/redeem")
                        .header("Authorization", "Bearer " + student2Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RedeemActivationCodeRequest(freshCode))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("BIZ-004"));

        // Teacher cannot reactivate a REVOKED enrollment via /reactivate -> 400 ENR-002
        mockMvc.perform(patch("/api/v1/teacher/courses/" + courseA1Id + "/enrollments/students/" + student2Id + "/reactivate")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new EnrollmentActionRequest("محاولة إعادة تفعيل بعد السحب"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ENR-002"));

        // Filter search by status=REVOKED returns Student 2
        mockMvc.perform(get("/api/v1/teacher/enrollments")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .queryParam("status", "REVOKED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].studentId").value(student2Id.toString()))
                .andExpect(jsonPath("$.data.items[0].status").value("REVOKED"));

        // 7. Explicit manual re-grant restores access cleanly!
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseA1Id + "/enrollments/manual")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ManualEnrollRequest(
                                student2Id,
                                Instant.now().minusSeconds(5),
                                Instant.now().plus(60, ChronoUnit.DAYS),
                                "تمت التسوية مع ولي الأمر وإعادة المنح"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.active").value(true));

        mockMvc.perform(get("/api/v1/student/courses/" + courseA1Id + "/lessons/" + lessonA1Id)
                        .header("Authorization", "Bearer " + student2Token))
                .andExpect(status().isOk());

        // 8. AUDIT LOG ASSERTIONS: every single lifecycle action + mandatory reason is recorded in audit_log
        List<Map<String, Object>> audits = jdbcTemplate.queryForList(
                "SELECT action, actor_id, meta::text AS meta_text FROM audit_log " +
                        "WHERE entity_type = 'ENROLLMENT' AND entity_id = ? ORDER BY id ASC",
                enrollmentId.toString());
        assertThat(audits).extracting(row -> (String) row.get("action")).containsExactly(
                "ENROLLMENT_MANUAL_GRANTED",
                "ENROLLMENT_SUSPENDED",
                "ENROLLMENT_REACTIVATED",
                "ENROLLMENT_EXPIRATION_UPDATED",
                "ENROLLMENT_REVOKED",
                "ENROLLMENT_MANUAL_GRANTED"
        );
        assertThat(audits).allSatisfy(row -> assertThat(row.get("actor_id")).isEqualTo(teacherAId));
        assertThat((String) audits.get(4).get("meta_text"))
                .contains("سحب الاشتراك لمشاركة الحساب بالمخالفة للشروط")
                .contains("\"newStatus\": \"REVOKED\"");

        // 9. NOTIFICATION ASSERTIONS: student received Arabic notifications for every lifecycle change
        List<Map<String, Object>> notifications = jdbcTemplate.queryForList(
                "SELECT type, title, body, payload::text AS payload_text FROM notifications " +
                        "WHERE user_id = ? ORDER BY id ASC",
                student2Id);
        assertThat(notifications).extracting(row -> (String) row.get("type")).containsExactly(
                "ENROLLMENT_GRANTED",
                "ENROLLMENT_SUSPENDED",
                "ENROLLMENT_REACTIVATED",
                "ENROLLMENT_UPDATED",
                "ENROLLMENT_REVOKED",
                "ENROLLMENT_GRANTED"
        );
        assertThat((String) notifications.get(4).get("body"))
                .contains("كيمياء عضوية شاملة")
                .contains("سحب الاشتراك لمشاركة الحساب بالمخالفة للشروط");
    }

    private String loginAndGetToken(String phone, String password) throws Exception {
        MvcResult loginRes = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(phone, password))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(loginRes.getResponse().getContentAsString())
                .at("/data/accessToken/accessToken").asText();
    }
}
