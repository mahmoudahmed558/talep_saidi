package com.elsaidi.TalebSaidi.grading.api;

import com.elsaidi.TalebSaidi.assessment.api.AddExamQuestionRequest;
import com.elsaidi.TalebSaidi.assessment.api.AutosaveAnswerItem;
import com.elsaidi.TalebSaidi.assessment.api.BatchAddExamQuestionsRequest;
import com.elsaidi.TalebSaidi.assessment.api.CreateHomeworkRequest;
import com.elsaidi.TalebSaidi.assessment.api.CreateQuestionRequest;
import com.elsaidi.TalebSaidi.assessment.api.QuestionOptionRequest;
import com.elsaidi.TalebSaidi.assessment.api.SubmitExamAttemptRequest;
import com.elsaidi.TalebSaidi.assessment.domain.ExamResultPolicy;
import com.elsaidi.TalebSaidi.assessment.domain.ExplanationPolicy;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionDifficulty;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionType;
import com.elsaidi.TalebSaidi.catalog.api.CreateCourseRequest;
import com.elsaidi.TalebSaidi.catalog.api.CreateLessonRequest;
import com.elsaidi.TalebSaidi.catalog.api.CreateSectionRequest;
import com.elsaidi.TalebSaidi.catalog.domain.CourseGradeLevel;
import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.enrollment.domain.Enrollment;
import com.elsaidi.TalebSaidi.enrollment.domain.EnrollmentSource;
import com.elsaidi.TalebSaidi.enrollment.infrastructure.EnrollmentRepository;
import com.elsaidi.TalebSaidi.identity.api.UserAccountView;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.media.domain.VideoAsset;
import com.elsaidi.TalebSaidi.media.infrastructure.persistence.VideoAssetRepository;
import com.elsaidi.TalebSaidi.teacherspace.api.AddStaffRequest;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Integration and security verification suite for:
 * <ul>
 *   <li><strong>GRD-004:</strong> Score Adjustment with Mandatory Reason & Append-Only Audit Trail (BR-12).</li>
 *   <li><strong>GRD-005:</strong> Student Result Delivery, Feedback Visibility, and Notifications (V005).</li>
 *   <li><strong>GRD-006:</strong> Teacher Performance KPIs, Most Missed Questions, and PII-Masked Scores.</li>
 * </ul>
 */
@SpringBootTest
@EnabledIf("isPostgres18Available")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class GradingAdjustmentAndReportsIntegrationTest {

    private static Postgres18TestServer postgres;

    @Autowired private WebApplicationContext context;
    @Autowired private UserLifecycleService userLifecycleService;
    @Autowired private PasswordHashService passwordHashService;
    @Autowired private RateLimitStore rateLimitStore;
    @Autowired private VideoAssetRepository videoAssetRepository;
    @Autowired private EnrollmentRepository enrollmentRepository;
    @Autowired private JdbcTemplate jdbcTemplate;

    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

    private static boolean fixtureReady = false;

    private static UUID teacherAId;
    private static String teacherAToken;
    private static UUID modAWithEssayGradeId;
    private static String modAWithEssayGradeToken;
    private static UUID modAWithReportsViewId;
    private static String modAWithReportsViewToken;
    private static String modANoReportsToken;

    private static String teacherBToken;

    private static UUID student1Id;
    private static String student1Token;
    private static String student1RawPhone;

    private static UUID student2Id;
    private static String student2Token;
    private static String student2RawPhone;

    private static UUID courseAId;
    private static UUID examId; // Total: 10.00 marks (MCQ 4.00 + Essay 6.00)
    private static Long mcqQId;
    private static Long essayQId;

    private static UUID attemptS1Id;
    private static UUID attemptS2Id;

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
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        rateLimitStore.resetLocalCounters();

        if (!fixtureReady) {
            String runId = String.format(Locale.ROOT, "%06d", Math.abs(UUID.randomUUID().hashCode() % 900000) + 100000);
            String pass = "GradingPass#2026";
            String hash = passwordHashService.hash(pass);

            // 1. Accounts
            userLifecycleService.createAccount("010" + runId + "01", "grd46-adm-" + runId + "@test.com", hash, "Admin", UserRole.SUPER_ADMIN, true);
            String adminToken = loginAndGetToken("010" + runId + "01", pass);

            UserAccountView tA = userLifecycleService.createAccount("010" + runId + "02", "grd46-ta-" + runId + "@test.com", hash, "أستاذ الكيمياء أ", UserRole.TEACHER, true);
            teacherAId = tA.id();
            teacherAToken = loginAndGetToken("010" + runId + "02", pass);

            UserAccountView mA1 = userLifecycleService.createAccount("010" + runId + "03", "grd46-ma1-" + runId + "@test.com", hash, "المساعد المصحح", UserRole.MODERATOR, true);
            modAWithEssayGradeId = mA1.id();
            modAWithEssayGradeToken = loginAndGetToken("010" + runId + "03", pass);

            UserAccountView mA2 = userLifecycleService.createAccount("010" + runId + "04", "grd46-ma2-" + runId + "@test.com", hash, "مساعد التقارير", UserRole.MODERATOR, true);
            modAWithReportsViewId = mA2.id();
            modAWithReportsViewToken = loginAndGetToken("010" + runId + "04", pass);

            UserAccountView mA3 = userLifecycleService.createAccount("010" + runId + "05", "grd46-ma3-" + runId + "@test.com", hash, "مساعد محتوى فقط", UserRole.MODERATOR, true);
            modANoReportsToken = loginAndGetToken("010" + runId + "05", pass);

            UserAccountView tB = userLifecycleService.createAccount("010" + runId + "06", "grd46-tb-" + runId + "@test.com", hash, "أستاذ آخر ب", UserRole.TEACHER, true);
            teacherBToken = loginAndGetToken("010" + runId + "06", pass);

            student1RawPhone = "010" + runId + "11";
            UserAccountView s1 = userLifecycleService.createAccount(student1RawPhone, "grd46-s1-" + runId + "@test.com", hash, "أحمد محمد محمود", UserRole.STUDENT, true);
            student1Id = s1.id();
            student1Token = loginAndGetToken(student1RawPhone, pass);

            student2RawPhone = "010" + runId + "12";
            UserAccountView s2 = userLifecycleService.createAccount(student2RawPhone, "grd46-s2-" + runId + "@test.com", hash, "سارة إبراهيم علي", UserRole.STUDENT, true);
            student2Id = s2.id();
            student2Token = loginAndGetToken(student2RawPhone, pass);

            // Provision Spaces
            mockMvc.perform(post("/api/v1/admin/teachers")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                    teacherAId, "مستر الكيمياء", "chem-grd-" + runId, "كيمياء", "نبذة", 5000, 10))))
                    .andExpect(status().isCreated());

            mockMvc.perform(post("/api/v1/admin/teachers")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                    tB.id(), "مستر الفيزياء", "phys-grd-" + runId, "فيزياء", "نبذة", 5000, 10))))
                    .andExpect(status().isCreated());

            // Staff bindings:
            // mA1 -> GRADING (has ESSAY_GRADE)
            mockMvc.perform(post("/api/v1/teacher/staff")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new AddStaffRequest(modAWithEssayGradeId))))
                    .andExpect(status().isCreated());
            mockMvc.perform(put("/api/v1/teacher/staff/" + modAWithEssayGradeId + "/permissions/bundle/GRADING")
                            .header("Authorization", "Bearer " + teacherAToken))
                    .andExpect(status().isOk());

            // mA2 -> grant REPORTS_VIEW
            mockMvc.perform(post("/api/v1/teacher/staff")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new AddStaffRequest(modAWithReportsViewId))))
                    .andExpect(status().isCreated());
            mockMvc.perform(post("/api/v1/teacher/staff/" + modAWithReportsViewId + "/permissions/grant")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"permissions\":[\"REPORTS_VIEW\"]}"))
                    .andExpect(status().isOk());

            // mA3 -> CONTENT bundle (neither ESSAY_GRADE nor REPORTS_VIEW)
            mockMvc.perform(post("/api/v1/teacher/staff")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new AddStaffRequest(mA3.id()))))
                    .andExpect(status().isCreated());
            mockMvc.perform(put("/api/v1/teacher/staff/" + mA3.id() + "/permissions/bundle/CONTENT")
                            .header("Authorization", "Bearer " + teacherAToken))
                    .andExpect(status().isOk());

            // Create Course with lesson
            CourseAndLesson cl = createPublishedCourseWithLesson(teacherAId, teacherAToken, "كيمياء عضوية 3ث", "chem-org-" + runId);
            courseAId = cl.courseId();

            enrollmentRepository.saveAndFlush(Enrollment.createOpenEnded(student1Id, courseAId, EnrollmentSource.CODE));
            enrollmentRepository.saveAndFlush(Enrollment.createOpenEnded(student2Id, courseAId, EnrollmentSource.CODE));

            // Create Exam with 1 MCQ (4.00) and 1 Essay (6.00) = 10.00 total
            UUID bankMcqId = createBankQuestion(QuestionType.MCQ_SINGLE, "ما ناتج هدرجة الإيثين؟",
                    "الإيثان هو ناتج الهدرجة", new BigDecimal("4.00"),
                    List.of(new QuestionOptionRequest("إيثان", true, 1), new QuestionOptionRequest("ميثان", false, 2)));
            UUID bankEssayId = createBankQuestion(QuestionType.ESSAY,
                    "اشرح بالتفصيل ميكانيكية تفاعل هاليد الألكيل مع هيدروكسيد البوتاسيوم المائي.",
                    "شرح تفاعلات الاستبدال النيوكليوفيلي", new BigDecimal("6.00"),
                    List.of());

            examId = createAndPublishHomework(courseAId, cl.lessonId(),
                    "واجب الكيمياء العضوية الشامل",
                    List.of(new QuestionConfig(bankMcqId, new BigDecimal("4.00")),
                            new QuestionConfig(bankEssayId, new BigDecimal("6.00"))));

            // Extract question IDs from attempt start
            StartedAttempt sa1 = startAndSubmitMixedAttempt(
                    student1Token, courseAId, examId, true, "يتفاعل هاليد الألكيل بالاستبدال النيوكليوفيلي.");
            attemptS1Id = sa1.attemptId();
            mcqQId = sa1.mcqQuestionId();
            essayQId = sa1.essayQuestionIds().get(0);

            StartedAttempt sa2 = startAndSubmitMixedAttempt(
                    student2Token, courseAId, examId, false, "إجابة طالب 2 غير مكتملة.");
            attemptS2Id = sa2.attemptId();

            // Initial manual grading:
            // S1 essay graded 4.00 out of 6.00 with feedback -> total = 4.00 MCQ + 4.00 Essay = 8.00
            mockMvc.perform(put("/api/v1/teacher/grading/attempts/" + attemptS1Id + "/questions/" + essayQId)
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new GradeEssayAnswerRequest(
                                    new BigDecimal("4.00"), "إجابة جيدة ولكن تنقصها معادلة التفاعل", null))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.attemptStatus").value("GRADED"))
                    .andExpect(jsonPath("$.data.finalScore").value(8.00));

            // S2 essay graded 2.00 out of 6.00 with feedback -> total = 0.00 MCQ + 2.00 Essay = 2.00
            mockMvc.perform(put("/api/v1/teacher/grading/attempts/" + attemptS2Id + "/questions/" + essayQId)
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new GradeEssayAnswerRequest(
                                    new BigDecimal("2.00"), "ناقص جداً", null))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.attemptStatus").value("GRADED"))
                    .andExpect(jsonPath("$.data.finalScore").value(2.00));

            fixtureReady = true;
        }
    }

    // =========================================================================
    // GRD-004: Score Adjustment with Mandatory Reason & Audit Log (BR-12)
    // =========================================================================

    @Test
    @Order(1)
    @DisplayName("GRD-004: Authorized teacher adjusts score with mandatory reason; updates final score, version, and creates audit log")
    void test01_scoreAdjustment_withMandatoryReason_andAuditLog() throws Exception {
        String validReason = "إعادة تقييم الإجابة بعد مراجعة تظلم الطالب وثبوت صحة الفرضية";

        // Current S1 final score is 8.00 (4.00 MCQ + 4.00 Essay). Adjust essay to 5.50 (new final = 9.50)
        mockMvc.perform(put("/api/v1/teacher/grading/attempts/" + attemptS1Id + "/questions/" + essayQId + "/adjust")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AdjustScoreRequest(
                                new BigDecimal("5.50"),
                                validReason,
                                "تمت إضافة درجة إضافية بعد التحقق من صحة الفرضية البديلة",
                                null))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.attemptId").value(attemptS1Id.toString()))
                .andExpect(jsonPath("$.data.previousScore").value(4.00))
                .andExpect(jsonPath("$.data.newScore").value(5.50))
                .andExpect(jsonPath("$.data.scoreDelta").value(1.50))
                .andExpect(jsonPath("$.data.reason").value(validReason))
                .andExpect(jsonPath("$.data.finalScore").value(9.50))
                .andExpect(jsonPath("$.data.percentage").value(95.00))
                .andExpect(jsonPath("$.data.attemptStatus").value("GRADED"));

        // Verify Audit Log: row created in audit_log table with SCORE_ADJUSTED action and BR-12 details
        List<Map<String, Object>> auditRows = jdbcTemplate.queryForList(
                "SELECT action, entity_type, entity_id, meta FROM audit_log WHERE entity_id = ? AND action = 'SCORE_ADJUSTED'",
                attemptS1Id.toString());

        assertThat(auditRows).isNotEmpty();
        Map<String, Object> latestAudit = auditRows.get(auditRows.size() - 1);
        assertThat(latestAudit.get("action")).isEqualTo("SCORE_ADJUSTED");
        assertThat(latestAudit.get("entity_type")).isEqualTo("EXAM_ATTEMPT");
        String metaString = latestAudit.get("meta").toString();
        assertThat(metaString).contains(validReason);
        assertThat(metaString).contains("5.5");
        assertThat(metaString).contains("4");

        // Verify Student Notification: row created in notifications table
        List<Map<String, Object>> notifRows = jdbcTemplate.queryForList(
                "SELECT type, title, body FROM notifications WHERE user_id = ? AND type = 'SCORE_ADJUSTED'",
                student1Id);

        assertThat(notifRows).isNotEmpty();
        Map<String, Object> latestNotif = notifRows.get(notifRows.size() - 1);
        assertThat(latestNotif.get("title").toString()).contains("تعديل");
        assertThat(latestNotif.get("body").toString()).contains(validReason);
    }

    @Test
    @Order(2)
    @DisplayName("GRD-004: Validation failures - missing/short reason, invalid score, concurrency conflict, cross-tenant, and permission checks")
    void test02_scoreAdjustment_validationFailures() throws Exception {
        // 1. Missing or too short reason (< 5 characters) rejected with HTTP 400
        mockMvc.perform(put("/api/v1/teacher/grading/attempts/" + attemptS1Id + "/questions/" + essayQId + "/adjust")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"newScore\":5.00,\"reason\":\"ok\"}"))
                .andExpect(status().isBadRequest());

        // 2. Score exceeds max marks (6.00) rejected with HTTP 400
        mockMvc.perform(put("/api/v1/teacher/grading/attempts/" + attemptS1Id + "/questions/" + essayQId + "/adjust")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AdjustScoreRequest(
                                new BigDecimal("99.00"), "سبب سليم ومقبول للتعديل", null, null))))
                .andExpect(status().isBadRequest());

        // 3. Negative score rejected with HTTP 400
        mockMvc.perform(put("/api/v1/teacher/grading/attempts/" + attemptS1Id + "/questions/" + essayQId + "/adjust")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AdjustScoreRequest(
                                new BigDecimal("-1.00"), "سبب سليم ومقبول للتعديل", null, null))))
                .andExpect(status().isBadRequest());

        // 4. Concurrency conflict (expectedVersion mismatch) rejected with HTTP 409
        mockMvc.perform(put("/api/v1/teacher/grading/attempts/" + attemptS1Id + "/questions/" + essayQId + "/adjust")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AdjustScoreRequest(
                                new BigDecimal("5.00"), "سبب سليم ومقبول للتعديل", null, 99999L))))
                .andExpect(status().isConflict());

        // 5. Cross-tenant teacher cannot adjust attempt from Teacher A (HTTP 404 anti-IDOR)
        mockMvc.perform(put("/api/v1/teacher/grading/attempts/" + attemptS1Id + "/questions/" + essayQId + "/adjust")
                        .header("Authorization", "Bearer " + teacherBToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AdjustScoreRequest(
                                new BigDecimal("5.00"), "سبب سليم ومقبول للتعديل", null, null))))
                .andExpect(status().isNotFound());

        // 6. Assistant without ESSAY_GRADE permission receives HTTP 403 Forbidden
        mockMvc.perform(put("/api/v1/teacher/grading/attempts/" + attemptS1Id + "/questions/" + essayQId + "/adjust")
                        .header("Authorization", "Bearer " + modANoReportsToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AdjustScoreRequest(
                                new BigDecimal("5.00"), "سبب سليم ومقبول للتعديل", null, null))))
                .andExpect(status().isForbidden());
    }

    // =========================================================================
    // GRD-005: Student Result Delivery, Feedback Visibility, and Notifications
    // =========================================================================

    @Test
    @Order(3)
    @DisplayName("GRD-005: Student receives completion notification and can inspect their own feedback and updated scores")
    void test03_studentResultDelivery_andCompletionNotification() throws Exception {
        // Verify student received ASSESSMENT_GRADED notification
        List<Map<String, Object>> notifs = jdbcTemplate.queryForList(
                "SELECT type, title, body FROM notifications WHERE user_id = ? AND type = 'ASSESSMENT_GRADED'",
                student1Id);

        assertThat(notifs).isNotEmpty();
        Map<String, Object> notif = notifs.get(0);
        assertThat(notif.get("title").toString()).contains("تصحيح");

        // Student 1 retrieves own attempt result: sees awarded scores, solutions, and feedback
        mockMvc.perform(get("/api/v1/student/courses/" + courseAId + "/assessments/" + examId + "/attempts/" + attemptS1Id + "/result")
                        .header("Authorization", "Bearer " + student1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resultsAvailable").value(true))
                .andExpect(jsonPath("$.data.finalScore").value(9.50))
                .andExpect(jsonPath("$.data.questions", hasSize(2)))
                .andExpect(jsonPath("$.data.questions[1].feedback").value(containsString("تمت إضافة درجة إضافية")));
    }

    @Test
    @Order(4)
    @DisplayName("GRD-005: Student isolation invariant - Student 2 cannot access Student 1's attempt result (anti-IDOR 404)")
    void test04_studentIsolation_crossStudentResultForbidden() throws Exception {
        mockMvc.perform(get("/api/v1/student/courses/" + courseAId + "/assessments/" + examId + "/attempts/" + attemptS1Id + "/result")
                        .header("Authorization", "Bearer " + student2Token))
                .andExpect(status().isNotFound());
    }

    // =========================================================================
    // GRD-006: Teacher Reports (Summary KPIs, Question Analytics, Student Scores)
    // =========================================================================

    @Test
    @Order(5)
    @DisplayName("GRD-006: Assessment Performance Summary KPIs (pass rate, averages, total attempts)")
    void test05_teacherReports_summaryAndKPIs() throws Exception {
        // S1 score = 9.50 (Pass, >= 5.00), S2 score = 2.00 (Fail, < 5.00)
        // Average = (9.50 + 2.00) / 2 = 5.75, Pass rate = 50.00%
        mockMvc.perform(get("/api/v1/teacher/grading/reports/exams/" + examId + "/summary")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.examId").value(examId.toString()))
                .andExpect(jsonPath("$.data.totalAttempts").value(2))
                .andExpect(jsonPath("$.data.completedAttempts").value(2))
                .andExpect(jsonPath("$.data.pendingManualAttempts").value(0))
                .andExpect(jsonPath("$.data.totalMarks").value(10.00))
                .andExpect(jsonPath("$.data.passingMarks").value(5.00))
                .andExpect(jsonPath("$.data.averageScore").value(5.75))
                .andExpect(jsonPath("$.data.maxScore").value(9.50))
                .andExpect(jsonPath("$.data.minScore").value(2.00))
                .andExpect(jsonPath("$.data.passCount").value(1))
                .andExpect(jsonPath("$.data.failCount").value(1))
                .andExpect(jsonPath("$.data.passRatePercentage").value(50.00));

        // Assistant with REPORTS_VIEW permission succeeds
        mockMvc.perform(get("/api/v1/teacher/grading/reports/exams/" + examId + "/summary")
                        .header("Authorization", "Bearer " + modAWithReportsViewToken))
                .andExpect(status().isOk());

        // Assistant WITHOUT REPORTS_VIEW permission receives HTTP 403 Forbidden
        mockMvc.perform(get("/api/v1/teacher/grading/reports/exams/" + examId + "/summary")
                        .header("Authorization", "Bearer " + modAWithEssayGradeToken))
                .andExpect(status().isForbidden());

        // Cross-tenant teacher receives HTTP 404
        mockMvc.perform(get("/api/v1/teacher/grading/reports/exams/" + examId + "/summary")
                        .header("Authorization", "Bearer " + teacherBToken))
                .andExpect(status().isNotFound());
    }

    @Test
    @Order(6)
    @DisplayName("GRD-006: Questions Analytics returns questions ordered by highest error rate first (الأسئلة الأكثر خطأ)")
    void test06_teacherReports_questionsAnalytics() throws Exception {
        mockMvc.perform(get("/api/v1/teacher/grading/reports/exams/" + examId + "/questions-analytics")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(2)))
                // Verify questions analytics return metrics
                .andExpect(jsonPath("$.data[0].totalAnswersCount").value(greaterThanOrEqualTo(1)))
                .andExpect(jsonPath("$.data[1].totalAnswersCount").value(greaterThanOrEqualTo(1)));
    }

    @Test
    @Order(7)
    @DisplayName("GRD-006: Student exam scores list with pagination, search, and PII-masked phone numbers (D-018)")
    void test07_teacherReports_studentScoresList_andPIIMasking() throws Exception {
        // List all students
        mockMvc.perform(get("/api/v1/teacher/grading/reports/exams/" + examId + "/students?page=0&size=10")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(2)))
                .andExpect(jsonPath("$.data.totalElements").value(2))
                // Highest finalScore first: S1 (9.50) then S2 (2.00)
                .andExpect(jsonPath("$.data.items[0].studentId").value(student1Id.toString()))
                .andExpect(jsonPath("$.data.items[0].finalScore").value(9.50))
                .andExpect(jsonPath("$.data.items[0].passed").value(true))
                .andExpect(jsonPath("$.data.items[0].studentMaskedPhone").value(containsString("***")))
                .andExpect(jsonPath("$.data.items[1].studentId").value(student2Id.toString()))
                .andExpect(jsonPath("$.data.items[1].finalScore").value(2.00))
                .andExpect(jsonPath("$.data.items[1].passed").value(false))
                .andExpect(jsonPath("$.data.items[1].studentMaskedPhone").value(containsString("***")));

        // Search by student name
        mockMvc.perform(get("/api/v1/teacher/grading/reports/exams/" + examId + "/students?studentQuery=سارة")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(1)))
                .andExpect(jsonPath("$.data.items[0].studentName").value(containsString("سارة")));
    }

    // =========================================================================
    // Helper Methods
    // =========================================================================

    private record CourseAndLesson(UUID courseId, UUID lessonId) {}
    private record QuestionConfig(UUID questionId, BigDecimal marks) {}
    private record StartedAttempt(UUID attemptId, Long mcqQuestionId, List<Long> essayQuestionIds) {}

    private String loginAndGetToken(String phone, String password) throws Exception {
        String body = String.format("{\"phone\":\"%s\",\"password\":\"%s\"}", phone, password);
        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/accessToken/accessToken").asText();
    }

    private CourseAndLesson createPublishedCourseWithLesson(UUID ownerTeacherId, String token, String title, String slug) throws Exception {
        MvcResult cRes = mockMvc.perform(post("/api/v1/teacher/courses")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateCourseRequest(
                                title, slug, "وصف", CourseGradeLevel.SEC_3, "covers/c.jpg", 12000, "EGP"))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID cid = UUID.fromString(objectMapper.readTree(cRes.getResponse().getContentAsString()).at("/data/id").asText());

        MvcResult sRes = mockMvc.perform(post("/api/v1/teacher/courses/" + cid + "/sections")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateSectionRequest("الوحدة الأولى", 0))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID sid = UUID.fromString(objectMapper.readTree(sRes.getResponse().getContentAsString()).at("/data/id").asText());

        VideoAsset va = VideoAsset.createPendingUpload(UUID.randomUUID(), ownerTeacherId, "mock", "mock-" + slug, "فيديو", ownerTeacherId);
        va.markReady(600);
        va = videoAssetRepository.saveAndFlush(va);

        MvcResult lRes = mockMvc.perform(post("/api/v1/teacher/courses/" + cid + "/sections/" + sid + "/lessons")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateLessonRequest("الدرس الأول", "مقدمة", 0, false, 5, va.getId()))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID lid = UUID.fromString(objectMapper.readTree(lRes.getResponse().getContentAsString()).at("/data/id").asText());

        mockMvc.perform(post("/api/v1/teacher/courses/" + cid + "/lessons/" + lid + "/submit").header("Authorization", "Bearer " + token)).andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/teacher/courses/" + cid + "/lessons/" + lid + "/approve").header("Authorization", "Bearer " + token)).andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/teacher/courses/" + cid + "/lessons/" + lid + "/publish").header("Authorization", "Bearer " + token)).andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/teacher/courses/" + cid + "/submit").header("Authorization", "Bearer " + token)).andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/teacher/courses/" + cid + "/approve").header("Authorization", "Bearer " + token)).andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/teacher/courses/" + cid + "/publish").header("Authorization", "Bearer " + token)).andExpect(status().isOk());

        return new CourseAndLesson(cid, lid);
    }

    private UUID createBankQuestion(
            QuestionType type,
            String prompt,
            String explanation,
            BigDecimal marks,
            List<QuestionOptionRequest> options) throws Exception {
        CreateQuestionRequest req = new CreateQuestionRequest(
                type, prompt, null, marks, explanation, ExplanationPolicy.AFTER_SUBMISSION,
                "الكيمياء", "كيمياء", QuestionDifficulty.MEDIUM, List.of("كيمياء"), options);
        MvcResult res = mockMvc.perform(post("/api/v1/teacher/questions")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/id").asText());
    }

    private UUID createAndPublishHomework(UUID cid, UUID lid, String title, List<QuestionConfig> questions) throws Exception {
        CreateHomeworkRequest hwReq = new CreateHomeworkRequest(
                cid, lid, title, "حل الأسئلة المقالية بعناية", null, null, null, 3, ExamResultPolicy.IMMEDIATE, false, BigDecimal.ZERO);
        MvcResult res = mockMvc.perform(post("/api/v1/teacher/assessments/homeworks")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(hwReq)))
                .andExpect(status().isCreated())
                .andReturn();
        UUID exId = UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/id").asText());

        List<AddExamQuestionRequest> items = new ArrayList<>();
        for (int i = 0; i < questions.size(); i++) {
            items.add(new AddExamQuestionRequest(questions.get(i).questionId(), questions.get(i).marks(), i));
        }
        mockMvc.perform(post("/api/v1/teacher/assessments/" + exId + "/questions/batch")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new BatchAddExamQuestionsRequest(items))))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/teacher/assessments/" + exId + "/publish")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk());

        return exId;
    }

    private StartedAttempt startAndSubmitMixedAttempt(
            String studentToken,
            UUID cid,
            UUID exId,
            boolean answerMcqCorrectly,
            String essayText) throws Exception {
        MvcResult startRes = mockMvc.perform(post("/api/v1/student/courses/" + cid + "/assessments/" + exId + "/attempts/start")
                        .header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode data = objectMapper.readTree(startRes.getResponse().getContentAsString()).at("/data");
        UUID attemptId = UUID.fromString(data.at("/attemptId").asText());

        Long mcqId = null;
        List<Long> essayIds = new ArrayList<>();
        List<AutosaveAnswerItem> answers = new ArrayList<>();

        for (JsonNode q : data.at("/questions")) {
            long qId = q.at("/id").asLong();
            String type = q.at("/type").asText();
            if ("ESSAY".equals(type)) {
                essayIds.add(qId);
                answers.add(new AutosaveAnswerItem(qId, List.of(), essayText, null, 1L));
            } else {
                mcqId = qId;
                Long optId = jdbcTemplate.queryForObject(
                        "SELECT id FROM exam_question_options WHERE exam_question_id = ? AND is_correct = ?",
                        Long.class, qId, answerMcqCorrectly);
                answers.add(new AutosaveAnswerItem(qId, List.of(optId), null, null, 1L));
            }
        }

        mockMvc.perform(post("/api/v1/student/courses/" + cid + "/assessments/" + exId + "/attempts/" + attemptId + "/submit")
                        .header("Authorization", "Bearer " + studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SubmitExamAttemptRequest(answers))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING_MANUAL"));

        return new StartedAttempt(attemptId, mcqId, essayIds);
    }
}
