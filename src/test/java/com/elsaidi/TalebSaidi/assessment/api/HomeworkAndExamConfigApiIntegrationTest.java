package com.elsaidi.TalebSaidi.assessment.api;

import com.elsaidi.TalebSaidi.assessment.domain.ExamResultPolicy;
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
import com.elsaidi.TalebSaidi.media.domain.VideoAsset;
import com.elsaidi.TalebSaidi.media.infrastructure.persistence.VideoAssetRepository;
import com.elsaidi.TalebSaidi.teacherspace.api.AddStaffRequest;
import com.elsaidi.TalebSaidi.teacherspace.api.CreateTeacherSpaceRequest;
import com.elsaidi.TalebSaidi.teacherspace.api.ModifyStaffPermissionsRequest;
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

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@EnabledIf("isPostgres18Available")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@DisplayName("ASM-003 & ASM-004: Homework Linked to Lesson & Scheduled Exam Configuration API Integration Tests")
class HomeworkAndExamConfigApiIntegrationTest {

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
    private static String teacherBToken;
    private static String modWithExamDraftToken;
    private static String modNoExamDraftToken;
    private static String enrolledStudentToken;
    private static String unenrolledStudentToken;
    private static String revokedStudentToken;

    private static UUID courseAId;
    private static UUID lessonAId;
    private static UUID courseBId;
    private static UUID lessonBId;

    private static UUID homeworkImmediateId;
    private static UUID homeworkAfterCloseId;
    private static UUID homeworkDraftId;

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
            String pass = "ExamCfg#Test2026";
            String hash = passwordHashService.hash(pass);
            String runId = String.format(java.util.Locale.ROOT, "%06d", Math.abs(UUID.randomUUID().hashCode() % 900000) + 100000);

            userLifecycleService.createAccount("010" + runId + "01", "asm-admin" + runId + "@test.com", hash, "Super Admin", UserRole.SUPER_ADMIN, true);
            String adminToken = loginAndGetToken("010" + runId + "01", pass);

            UserAccountView ta = userLifecycleService.createAccount("010" + runId + "02", "asm-ta" + runId + "@test.com", hash, "الأستاذ عماد", UserRole.TEACHER, true);
            teacherAId = ta.id();
            teacherAToken = loginAndGetToken("010" + runId + "02", pass);

            UserAccountView tb = userLifecycleService.createAccount("010" + runId + "03", "asm-tb" + runId + "@test.com", hash, "الأستاذ أشرف", UserRole.TEACHER, true);
            teacherBToken = loginAndGetToken("010" + runId + "03", pass);

            UserAccountView modDraft = userLifecycleService.createAccount("010" + runId + "04", "asm-mod1" + runId + "@test.com", hash, "مساعد امتحانات", UserRole.MODERATOR, true);
            UserAccountView modNoDraft = userLifecycleService.createAccount("010" + runId + "05", "asm-mod2" + runId + "@test.com", hash, "مساعد محتوى", UserRole.MODERATOR, true);

            UserAccountView sEnrolled = userLifecycleService.createStudentAccount("010" + runId + "11", "asm-s1" + runId + "@test.com", hash, "طالب مشترك", GradeLevel.SEC_3, "أسيوط", "01044441111", true);
            enrolledStudentToken = loginAndGetToken("010" + runId + "11", pass);

            userLifecycleService.createStudentAccount("010" + runId + "12", "asm-s2" + runId + "@test.com", hash, "طالب غير مشترك", GradeLevel.SEC_3, "قنا", "01044442222", true);
            unenrolledStudentToken = loginAndGetToken("010" + runId + "12", pass);

            UserAccountView sRevoked = userLifecycleService.createStudentAccount("010" + runId + "13", "asm-s3" + runId + "@test.com", hash, "طالب ملغي", GradeLevel.SEC_3, "سوهاج", "01044443333", true);
            revokedStudentToken = loginAndGetToken("010" + runId + "13", pass);

            mockMvc.perform(post("/api/v1/admin/teachers")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                    teacherAId, "مستر عماد رياضيات", "emad-math-" + runId, "رياضيات", "نبذة", 5000, 10))))
                    .andExpect(status().isCreated());
            mockMvc.perform(post("/api/v1/admin/teachers")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                    tb.id(), "مستر أشرف فيزياء", "ashraf-phys-" + runId, "فيزياء", "نبذة", 5000, 10))))
                    .andExpect(status().isCreated());

            // Assign moderators
            mockMvc.perform(post("/api/v1/teacher/staff")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new AddStaffRequest(modDraft.id()))))
                    .andExpect(status().isCreated());
            mockMvc.perform(post("/api/v1/teacher/staff/" + modDraft.id() + "/permissions/grant")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new ModifyStaffPermissionsRequest(Set.of(StaffPermission.EXAM_DRAFT)))))
                    .andExpect(status().isOk());
            modWithExamDraftToken = loginAndGetToken("010" + runId + "04", pass);

            mockMvc.perform(post("/api/v1/teacher/staff")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new AddStaffRequest(modNoDraft.id()))))
                    .andExpect(status().isCreated());
            mockMvc.perform(post("/api/v1/teacher/staff/" + modNoDraft.id() + "/permissions/grant")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new ModifyStaffPermissionsRequest(Set.of(StaffPermission.CONTENT_WRITE)))))
                    .andExpect(status().isOk());
            modNoExamDraftToken = loginAndGetToken("010" + runId + "05", pass);

            // Course A + published Lesson A
            MvcResult caRes = mockMvc.perform(post("/api/v1/teacher/courses")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateCourseRequest(
                                    "تفاضل وتكامل 3ث", "calc-3sec-asm", "كورس التفاضل", CourseGradeLevel.SEC_3, "covers/m.jpg", 20000, "EGP"))))
                    .andExpect(status().isCreated())
                    .andReturn();
            courseAId = UUID.fromString(objectMapper.readTree(caRes.getResponse().getContentAsString()).at("/data/id").asText());

            MvcResult secA = mockMvc.perform(post("/api/v1/teacher/courses/" + courseAId + "/sections")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateSectionRequest("الوحدة الأولى", 0))))
                    .andExpect(status().isCreated())
                    .andReturn();
            UUID secAId = UUID.fromString(objectMapper.readTree(secA.getResponse().getContentAsString()).at("/data/id").asText());

            VideoAsset va = VideoAsset.createPendingUpload(UUID.randomUUID(), teacherAId, "mock", "mock-asm-" + runId, "درس 1", teacherAId);
            va.markReady(900);
            va = videoAssetRepository.saveAndFlush(va);

            MvcResult lesA = mockMvc.perform(post("/api/v1/teacher/courses/" + courseAId + "/sections/" + secAId + "/lessons")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateLessonRequest("الاشتقاق الضمني", "شرح", 0, false, 5, va.getId()))))
                    .andExpect(status().isCreated())
                    .andReturn();
            lessonAId = UUID.fromString(objectMapper.readTree(lesA.getResponse().getContentAsString()).at("/data/id").asText());

            mockMvc.perform(post("/api/v1/teacher/courses/" + courseAId + "/lessons/" + lessonAId + "/submit").header("Authorization", "Bearer " + teacherAToken)).andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/teacher/courses/" + courseAId + "/lessons/" + lessonAId + "/approve").header("Authorization", "Bearer " + teacherAToken)).andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/teacher/courses/" + courseAId + "/lessons/" + lessonAId + "/publish").header("Authorization", "Bearer " + teacherAToken)).andExpect(status().isOk());

            mockMvc.perform(post("/api/v1/teacher/courses/" + courseAId + "/submit").header("Authorization", "Bearer " + teacherAToken)).andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/teacher/courses/" + courseAId + "/approve").header("Authorization", "Bearer " + teacherAToken)).andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/teacher/courses/" + courseAId + "/publish").header("Authorization", "Bearer " + teacherAToken)).andExpect(status().isOk());

            // Course B + Lesson B (for cross-course binding negative tests)
            MvcResult cbRes = mockMvc.perform(post("/api/v1/teacher/courses")
                            .header("Authorization", "Bearer " + teacherBToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateCourseRequest(
                                    "فيزياء ب", "phys-b-asm", "كورس ب", CourseGradeLevel.SEC_3, "covers/b.jpg", 15000, "EGP"))))
                    .andExpect(status().isCreated())
                    .andReturn();
            courseBId = UUID.fromString(objectMapper.readTree(cbRes.getResponse().getContentAsString()).at("/data/id").asText());

            MvcResult secB = mockMvc.perform(post("/api/v1/teacher/courses/" + courseBId + "/sections")
                            .header("Authorization", "Bearer " + teacherBToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateSectionRequest("قسم ب", 0))))
                    .andExpect(status().isCreated())
                    .andReturn();
            UUID secBId = UUID.fromString(objectMapper.readTree(secB.getResponse().getContentAsString()).at("/data/id").asText());

            MvcResult lesB = mockMvc.perform(post("/api/v1/teacher/courses/" + courseBId + "/sections/" + secBId + "/lessons")
                            .header("Authorization", "Bearer " + teacherBToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateLessonRequest("درس ب", "شرح", 0, false, 5, null))))
                    .andExpect(status().isCreated())
                    .andReturn();
            lessonBId = UUID.fromString(objectMapper.readTree(lesB.getResponse().getContentAsString()).at("/data/id").asText());

            // Seed enrollments: sEnrolled = ACTIVE, sRevoked = REVOKED
            enrollmentRepository.saveAndFlush(Enrollment.createOpenEnded(sEnrolled.id(), courseAId, EnrollmentSource.CODE));
            Enrollment revoked = Enrollment.createOpenEnded(sRevoked.id(), courseAId, EnrollmentSource.CODE);
            revoked.revoke("سحب الاشتراك للاختبار", teacherAId, Instant.now());
            enrollmentRepository.saveAndFlush(revoked);

            fixtureReady = true;
        }
    }

    @Test
    @Order(1)
    @DisplayName("ASM-003: Teacher & EXAM_DRAFT Moderator create lesson-linked Homeworks, enforce course/lesson binding, optimistic versioning, and audit")
    void createUpdateAndValidateHomeworks() throws Exception {
        // 1. Homework with IMMEDIATE policy (no due date)
        CreateHomeworkRequest hw1 = new CreateHomeworkRequest(
                courseAId, lessonAId, "واجب الاشتقاق الضمني 1", "حل التمارين",
                null, null, null, 3, ExamResultPolicy.IMMEDIATE, true, new BigDecimal("15.00"));
        MvcResult r1 = mockMvc.perform(post("/api/v1/teacher/assessments/homeworks")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(hw1)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.kind").value("HOMEWORK"))
                .andExpect(jsonPath("$.data.lessonId").value(lessonAId.toString()))
                .andExpect(jsonPath("$.data.resultPolicy").value("IMMEDIATE"))
                .andExpect(jsonPath("$.data.maxAttempts").value(3))
                .andExpect(jsonPath("$.data.version").value(0))
                .andReturn();
        homeworkImmediateId = UUID.fromString(objectMapper.readTree(r1.getResponse().getContentAsString()).at("/data/id").asText());

        // 2. Authorized Moderator (EXAM_DRAFT) creates Homework with AFTER_CLOSE & due date
        Instant dueAt = Instant.now().plus(7, ChronoUnit.DAYS);
        CreateHomeworkRequest hw2 = new CreateHomeworkRequest(
                courseAId, lessonAId, "واجب الاشتقاق الضمني 2", "يسلم قبل نهاية الأسبوع",
                null, dueAt, 45, 2, ExamResultPolicy.AFTER_CLOSE, false, new BigDecimal("20.00"));
        MvcResult r2 = mockMvc.perform(post("/api/v1/teacher/assessments/homeworks")
                        .header("Authorization", "Bearer " + modWithExamDraftToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(hw2)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.teacherId").value(teacherAId.toString()))
                .andExpect(jsonPath("$.data.resultPolicy").value("AFTER_CLOSE"))
                .andReturn();
        homeworkAfterCloseId = UUID.fromString(objectMapper.readTree(r2.getResponse().getContentAsString()).at("/data/id").asText());

        // 3. Draft Homework (remains DRAFT to verify students never see unpublished drafts!)
        CreateHomeworkRequest hw3 = new CreateHomeworkRequest(
                courseAId, lessonAId, "مسودة واجب غير منشور", null,
                null, null, null, 1, ExamResultPolicy.MANUAL, false, new BigDecimal("10.00"));
        MvcResult r3 = mockMvc.perform(post("/api/v1/teacher/assessments/homeworks")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(hw3)))
                .andExpect(status().isCreated())
                .andReturn();
        homeworkDraftId = UUID.fromString(objectMapper.readTree(r3.getResponse().getContentAsString()).at("/data/id").asText());

        // Cross-course lesson binding rejected (404 CAT-010)
        CreateHomeworkRequest crossLesson = new CreateHomeworkRequest(
                courseAId, lessonBId, "واجب مرتبط بدرس آخر", null,
                null, null, null, 2, ExamResultPolicy.IMMEDIATE, false, BigDecimal.TEN);
        mockMvc.perform(post("/api/v1/teacher/assessments/homeworks")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(crossLesson)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CAT-010"));

        // Update Homework with matching version -> version increments to 1; stale version -> 409 BIZ-001
        UpdateAssessmentRequest upd = new UpdateAssessmentRequest(
                lessonAId, "واجب الاشتقاق الضمني 1 (محدث)", "تعليمات محدثة",
                null, null, null, 5, ExamResultPolicy.IMMEDIATE, true, new BigDecimal("18.00"), 0L);
        mockMvc.perform(put("/api/v1/teacher/assessments/" + homeworkImmediateId)
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(upd)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(1))
                .andExpect(jsonPath("$.data.maxAttempts").value(5));

        mockMvc.perform(put("/api/v1/teacher/assessments/" + homeworkImmediateId)
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(upd)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BIZ-001"));

        // Verify audit entries
        List<Map<String, Object>> audits = jdbcTemplate.queryForList(
                "SELECT action FROM audit_log WHERE entity_type = 'EXAM' AND entity_id = ? ORDER BY id ASC",
                homeworkImmediateId.toString());
        assertThat(audits).extracting(r -> (String) r.get("action"))
                .containsExactly("HOMEWORK_CREATED", "ASSESSMENT_UPDATED");
    }

    @Test
    @Order(2)
    @DisplayName("ASM-004: Scheduled Exam enforces BR-06 timing window, edge dates, duration <= window, RBAC (EXAM_DRAFT), and Teacher-only archive")
    void scheduledExamConfigAndEdgeDates() throws Exception {
        Instant startsAt = Instant.now().plus(2, ChronoUnit.DAYS);
        Instant endsAt = startsAt.plus(120, ChronoUnit.MINUTES);

        // Valid scheduled Exam
        CreateExamRequest validExam = new CreateExamRequest(
                courseAId, null, "امتحان الوحدة الأولى - تفاضل", "مدة الامتحان ساعة واحدة",
                startsAt, endsAt, 60, 1, ExamResultPolicy.AFTER_CLOSE, true, new BigDecimal("50.00"));
        MvcResult examRes = mockMvc.perform(post("/api/v1/teacher/assessments/exams")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validExam)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.kind").value("EXAM"))
                .andExpect(jsonPath("$.data.durationMin").value(60))
                .andExpect(jsonPath("$.data.totalMarks").value(50.0))
                .andExpect(jsonPath("$.data.windowState").value("UPCOMING"))
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andReturn();
        UUID examId = UUID.fromString(objectMapper.readTree(examRes.getResponse().getContentAsString()).at("/data/id").asText());

        // Edge date 1: durationMin (121m) > window (120m) -> 400 ASM-006
        CreateExamRequest tooLongDuration = new CreateExamRequest(
                courseAId, null, "امتحان غير صالح", null,
                startsAt, endsAt, 121, 1, ExamResultPolicy.IMMEDIATE, false, new BigDecimal("50.00"));
        mockMvc.perform(post("/api/v1/teacher/assessments/exams")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(tooLongDuration)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ASM-006"));

        // Edge date 2: endsAt == startsAt -> 400 ASM-006
        CreateExamRequest zeroWindow = new CreateExamRequest(
                courseAId, null, "امتحان صفر دقيقة", null,
                startsAt, startsAt, 30, 1, ExamResultPolicy.IMMEDIATE, false, new BigDecimal("50.00"));
        mockMvc.perform(post("/api/v1/teacher/assessments/exams")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(zeroWindow)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ASM-006"));

        // Edge date 3: endsAt in past -> 400 ASM-006
        CreateExamRequest pastExam = new CreateExamRequest(
                courseAId, null, "امتحان ماضي", null,
                Instant.now().minus(3, ChronoUnit.HOURS), Instant.now().minus(1, ChronoUnit.HOURS),
                30, 1, ExamResultPolicy.IMMEDIATE, false, new BigDecimal("20.00"));
        mockMvc.perform(post("/api/v1/teacher/assessments/exams")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(pastExam)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ASM-006"));

        // Moderator WITHOUT EXAM_DRAFT gets 403; Moderator WITH EXAM_DRAFT cannot archive (Teacher owner only!)
        mockMvc.perform(get("/api/v1/teacher/assessments")
                        .header("Authorization", "Bearer " + modNoExamDraftToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(patch("/api/v1/teacher/assessments/" + examId + "/archive")
                        .header("Authorization", "Bearer " + modWithExamDraftToken))
                .andExpect(status().isForbidden());

        // Teacher archives exam cleanly
        mockMvc.perform(patch("/api/v1/teacher/assessments/" + examId + "/archive")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ARCHIVED"));
    }

    @Test
    @Order(3)
    @DisplayName("ASM-003 DoD: Published Homework is visible ONLY to actively enrolled students, hides DRAFTs, enforces answer policy, and freezes edits (BR-07)")
    void studentHomeworkVisibilityEnrollmentAndAnswerPolicy() throws Exception {
        // Publish homeworkImmediateId and homeworkAfterCloseId (leaving homeworkDraftId as DRAFT)
        jdbcTemplate.update(
                "UPDATE exams SET status = 'PUBLISHED', approved_by = ? WHERE id IN (?, ?)",
                teacherAId, homeworkImmediateId, homeworkAfterCloseId);

        // 1. Enrolled student sees ONLY the 2 PUBLISHED homeworks (never DRAFT!), with accurate answer visibility flags
        mockMvc.perform(get("/api/v1/student/courses/" + courseAId + "/lessons/" + lessonAId + "/homeworks")
                        .header("Authorization", "Bearer " + enrolledStudentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].id").value(homeworkImmediateId.toString()))
                .andExpect(jsonPath("$.data[0].resultPolicy").value("IMMEDIATE"))
                .andExpect(jsonPath("$.data[0].answersVisibleAfterSubmission").value(true))
                .andExpect(jsonPath("$.data[1].id").value(homeworkAfterCloseId.toString()))
                .andExpect(jsonPath("$.data[1].resultPolicy").value("AFTER_CLOSE"))
                .andExpect(jsonPath("$.data[1].answersVisibleAfterSubmission").value(false));

        // Direct-ID lookup of DRAFT homework fails closed with 404 ASM-004
        mockMvc.perform(get("/api/v1/student/courses/" + courseAId + "/assessments/" + homeworkDraftId)
                        .header("Authorization", "Bearer " + enrolledStudentToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ASM-004"));

        // 2. Unenrolled student is DENIED with 403 BIZ-004
        mockMvc.perform(get("/api/v1/student/courses/" + courseAId + "/lessons/" + lessonAId + "/homeworks")
                        .header("Authorization", "Bearer " + unenrolledStudentToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("BIZ-004"));

        // 3. Revoked student is DENIED with 403 BIZ-004
        mockMvc.perform(get("/api/v1/student/courses/" + courseAId + "/lessons/" + lessonAId + "/homeworks")
                        .header("Authorization", "Bearer " + revokedStudentToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("BIZ-004"));

        // 4. Unauthenticated guest -> 401
        mockMvc.perform(get("/api/v1/student/courses/" + courseAId + "/lessons/" + lessonAId + "/homeworks"))
                .andExpect(status().isUnauthorized());

        // 5. Published homework is FROZEN (BR-07): Teacher cannot mutate configuration -> 400 ASM-005
        UpdateAssessmentRequest frozenUpdate = new UpdateAssessmentRequest(
                lessonAId, "محاولة تعديل منشور", null, null, null, null, 3, ExamResultPolicy.IMMEDIATE, false, BigDecimal.TEN, null);
        mockMvc.perform(put("/api/v1/teacher/assessments/" + homeworkImmediateId)
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(frozenUpdate)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ASM-005"));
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
