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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end PostgreSQL 18.6 integration, security, idempotency, and concurrency test suite for:
 * <ul>
 *   <li><strong>GRD-001:</strong> Manual Grading Queue (PENDING_MANUAL query, exam/course/student filters, paging,
 *       strict teacher scope isolation, ESSAY_GRADE permission enforcement).</li>
 *   <li><strong>GRD-002:</strong> Essay Grading & Feedback (max marks validation, grader identity, comment/feedback,
 *       transaction atomicity, idempotent replay, conflicting duplicate rejection).</li>
 *   <li><strong>GRD-003:</strong> Final Score Aggregation (sub-scores sum, incomplete essays stay PENDING_MANUAL with
 *       null finalScore, maxScore & percentage rounding, scoreVersion bump, student result reflection).</li>
 * </ul>
 */
@SpringBootTest
@EnabledIf("isPostgres18Available")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class ManualGradingAndFinalScoreIntegrationTest {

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
    private static String modANoEssayGradeToken;

    private static String teacherBToken;
    private static String modBToken;
    private static String supportToken;

    private static UUID student1Id;
    private static String student1Token;
    private static String student1RawPhone;
    private static UUID student2Id;
    private static String student2Token;

    private static UUID courseA1Id;
    private static UUID courseA2Id;
    private static UUID exam1Id; // Course A1: MCQ 2.50 + Essay1 3.50 + Essay2 4.00 = 10.00
    private static UUID exam2Id; // Course A2: MCQ 2.00 + Essay 3.00 = 5.00

    private static UUID attemptS1Exam1Id;
    private static Long exam1McqQId;
    private static Long exam1Essay1QId;
    private static Long exam1Essay2QId;

    private static UUID attemptS2Exam1Id;
    private static UUID attemptS2Exam2Id;
    private static Long exam2EssayQId;

    private static UUID attemptInProgressId;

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

            // 1. Accounts: Admin, Teacher A, Mod A (ESSAY_GRADE), Mod A (NO ESSAY_GRADE), Teacher B, Mod B, Support
            userLifecycleService.createAccount("010" + runId + "01", "grd10-adm-" + runId + "@test.com", hash, "Admin", UserRole.SUPER_ADMIN, true);
            String adminToken = loginAndGetToken("010" + runId + "01", pass);

            UserAccountView tA = userLifecycleService.createAccount("010" + runId + "02", "grd10-ta-" + runId + "@test.com", hash, "أستاذ الفيزياء أ", UserRole.TEACHER, true);
            teacherAId = tA.id();
            teacherAToken = loginAndGetToken("010" + runId + "02", pass);

            UserAccountView mA1 = userLifecycleService.createAccount("010" + runId + "03", "grd10-ma1-" + runId + "@test.com", hash, "المساعد المصحح", UserRole.MODERATOR, true);
            modAWithEssayGradeId = mA1.id();
            modAWithEssayGradeToken = loginAndGetToken("010" + runId + "03", pass);

            UserAccountView mA2 = userLifecycleService.createAccount("010" + runId + "04", "grd10-ma2-" + runId + "@test.com", hash, "مساعد المحتوى فقط", UserRole.MODERATOR, true);
            modANoEssayGradeToken = loginAndGetToken("010" + runId + "04", pass);

            UserAccountView tB = userLifecycleService.createAccount("010" + runId + "05", "grd10-tb-" + runId + "@test.com", hash, "أستاذ الأحياء ب", UserRole.TEACHER, true);
            teacherBToken = loginAndGetToken("010" + runId + "05", pass);

            UserAccountView mB = userLifecycleService.createAccount("010" + runId + "06", "grd10-mb-" + runId + "@test.com", hash, "مساعد ب", UserRole.MODERATOR, true);
            modBToken = loginAndGetToken("010" + runId + "06", pass);

            userLifecycleService.createAccount("010" + runId + "07", "grd10-sup-" + runId + "@test.com", hash, "دعم فني", UserRole.SUPPORT, true);
            supportToken = loginAndGetToken("010" + runId + "07", pass);

            // Provision Teacher A & Teacher B spaces
            mockMvc.perform(post("/api/v1/admin/teachers")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                    teacherAId, "مستر الفيزياء", "phys-grd10-" + runId, "فيزياء", "نبذة", 5000, 10))))
                    .andExpect(status().isCreated());

            mockMvc.perform(post("/api/v1/admin/teachers")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                    tB.id(), "مستر الأحياء", "bio-grd10-" + runId, "أحياء", "نبذة", 5000, 10))))
                    .andExpect(status().isCreated());

            // Bind Mod A1 -> GRADING bundle (ESSAY_GRADE), Mod A2 -> CONTENT bundle (NO ESSAY_GRADE)
            mockMvc.perform(post("/api/v1/teacher/staff")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new AddStaffRequest(modAWithEssayGradeId))))
                    .andExpect(status().isCreated());
            mockMvc.perform(put("/api/v1/teacher/staff/" + modAWithEssayGradeId + "/permissions/bundle/GRADING")
                            .header("Authorization", "Bearer " + teacherAToken))
                    .andExpect(status().isOk());

            mockMvc.perform(post("/api/v1/teacher/staff")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new AddStaffRequest(mA2.id()))))
                    .andExpect(status().isCreated());
            mockMvc.perform(put("/api/v1/teacher/staff/" + mA2.id() + "/permissions/bundle/CONTENT")
                            .header("Authorization", "Bearer " + teacherAToken))
                    .andExpect(status().isOk());

            // Bind Mod B -> FULL bundle inside Teacher B space
            mockMvc.perform(post("/api/v1/teacher/staff")
                            .header("Authorization", "Bearer " + teacherBToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new AddStaffRequest(mB.id()))))
                    .andExpect(status().isCreated());
            mockMvc.perform(put("/api/v1/teacher/staff/" + mB.id() + "/permissions/bundle/FULL")
                            .header("Authorization", "Bearer " + teacherBToken))
                    .andExpect(status().isOk());

            // 2. Create & publish two courses with lessons under Teacher A
            CourseAndLesson cl1 = createPublishedCourseWithLesson(teacherAId, teacherAToken, "فيزياء كهربية 3ث", "phys-elec-" + runId);
            courseA1Id = cl1.courseId();
            CourseAndLesson cl2 = createPublishedCourseWithLesson(teacherAId, teacherAToken, "فيزياء حديثة 3ث", "phys-mod-" + runId);
            courseA2Id = cl2.courseId();

            // 3. Create Students 1 & 2 and enroll in both courses
            student1RawPhone = "010" + runId + "11";
            UserAccountView s1 = userLifecycleService.createAccount(student1RawPhone, "grd10-s1-" + runId + "@test.com", hash, "أحمد الصعيدي", UserRole.STUDENT, true);
            student1Id = s1.id();
            student1Token = loginAndGetToken(student1RawPhone, pass);
            enrollmentRepository.saveAndFlush(Enrollment.createOpenEnded(student1Id, courseA1Id, EnrollmentSource.CODE));
            enrollmentRepository.saveAndFlush(Enrollment.createOpenEnded(student1Id, courseA2Id, EnrollmentSource.CODE));

            UserAccountView s2 = userLifecycleService.createAccount("010" + runId + "12", "grd10-s2-" + runId + "@test.com", hash, "فاطمة محمود", UserRole.STUDENT, true);
            student2Id = s2.id();
            student2Token = loginAndGetToken("010" + runId + "12", pass);
            enrollmentRepository.saveAndFlush(Enrollment.createOpenEnded(student2Id, courseA1Id, EnrollmentSource.CODE));
            enrollmentRepository.saveAndFlush(Enrollment.createOpenEnded(student2Id, courseA2Id, EnrollmentSource.CODE));

            // 4. Question Bank items (MCQ + Essay 1 + Essay 2)
            UUID mcqBankId = createBankQuestion(QuestionType.MCQ_SINGLE, "وحدة قياس شدة التيار الكهربي هي؟",
                    "الأمبير هو وحدة قياس شدة التيار", new BigDecimal("2.50"),
                    List.of(new QuestionOptionRequest("الأمبير", true, 0), new QuestionOptionRequest("الفولت", false, 1)));
            UUID essay1BankId = createBankQuestion(QuestionType.ESSAY, "اشرح قانون أوم للدائرة المغلقة؟",
                    "نموذج: VB = I(R + r) مع توضيح المقاومة الداخلية", new BigDecimal("3.50"), List.of());
            UUID essay2BankId = createBankQuestion(QuestionType.ESSAY, "فسّر ظاهرة الحث الكهرومغناطيسي؟",
                    "نموذج: تغير الفيض المغناطيسي يولد قوة دافعة مستحثة", new BigDecimal("4.00"), List.of());

            // 5. Publish Exam 1 (Course A1: MCQ 2.50 + Essay1 3.50 + Essay2 4.00 = 10.00)
            exam1Id = createAndPublishHomework(courseA1Id, cl1.lessonId(), "واجب الكهربية الشامل",
                    List.of(
                            new QuestionConfig(mcqBankId, new BigDecimal("2.50")),
                            new QuestionConfig(essay1BankId, new BigDecimal("3.50")),
                            new QuestionConfig(essay2BankId, new BigDecimal("4.00"))
                    ));

            // Publish Exam 2 (Course A2: MCQ 2.00 + Essay 3.00 = 5.00)
            exam2Id = createAndPublishHomework(courseA2Id, cl2.lessonId(), "واجب الفيزياء الحديثة",
                    List.of(
                            new QuestionConfig(mcqBankId, new BigDecimal("2.00")),
                            new QuestionConfig(essay1BankId, new BigDecimal("3.00"))
                    ));

            // 6. Submit 3 PENDING_MANUAL attempts + 1 IN_PROGRESS attempt
            StartedAttempt s1e1 = startAndSubmitMixedAttempt(student1Token, courseA1Id, exam1Id, true, "VB = I(R+r)", "يتولد تيار مستحث");
            attemptS1Exam1Id = s1e1.attemptId();
            exam1McqQId = s1e1.mcqQuestionId();
            exam1Essay1QId = s1e1.essayQuestionIds().get(0);
            exam1Essay2QId = s1e1.essayQuestionIds().get(1);

            StartedAttempt s2e1 = startAndSubmitMixedAttempt(student2Token, courseA1Id, exam1Id, true, "إجابة فاطمة للسؤال الأول", "إجابة فاطمة للسؤال الثاني");
            attemptS2Exam1Id = s2e1.attemptId();

            StartedAttempt s2e2 = startAndSubmitMixedAttempt(student2Token, courseA2Id, exam2Id, true, "إجابة فاطمة في الفيزياء الحديثة", null);
            attemptS2Exam2Id = s2e2.attemptId();
            exam2EssayQId = s2e2.essayQuestionIds().get(0);

            // Student 1 starts an attempt on Exam 2 and leaves it IN_PROGRESS
            MvcResult inProgRes = mockMvc.perform(post("/api/v1/student/courses/" + courseA2Id + "/assessments/" + exam2Id + "/attempts/start")
                            .header("Authorization", "Bearer " + student1Token))
                    .andExpect(status().isCreated())
                    .andReturn();
            attemptInProgressId = UUID.fromString(objectMapper.readTree(inProgRes.getResponse().getContentAsString()).at("/data/attemptId").asText());

            fixtureReady = true;
        }
    }

    @Test
    @Order(1)
    @DisplayName("GRD-001: Manual grading queue filtering (exam/course/student/query), paging, RBAC (ESSAY_GRADE), and strict Tenant A/B isolation")
    void test01_ManualGradingQueueFilteringPagingRbacAndTenantIsolation() throws Exception {
        // 1. Teacher A sees all 3 PENDING_MANUAL attempts (IN_PROGRESS is excluded!), with masked student phones
        MvcResult queueRes = mockMvc.perform(get("/api/v1/teacher/grading/queue")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(3))
                .andExpect(jsonPath("$.data.items", hasSize(3)))
                .andExpect(jsonPath("$.data.items[0].attemptId").value(attemptS1Exam1Id.toString()))
                .andExpect(jsonPath("$.data.items[0].status").value("PENDING_MANUAL"))
                .andExpect(jsonPath("$.data.items[0].autoScore").value(2.50))
                .andExpect(jsonPath("$.data.items[0].finalScore").doesNotExist())
                .andExpect(jsonPath("$.data.items[0].maxScore").value(10.00))
                .andExpect(jsonPath("$.data.items[0].totalEssayCount").value(2))
                .andExpect(jsonPath("$.data.items[0].gradedEssayCount").value(0))
                .andExpect(jsonPath("$.data.items[0].pendingEssayCount").value(2))
                .andReturn();
        assertThat(queueRes.getResponse().getContentAsString()).doesNotContain(student1RawPhone);

        // 2. Filter by examId, courseId, studentId, and Arabic studentQuery
        mockMvc.perform(get("/api/v1/teacher/grading/queue")
                        .param("examId", exam2Id.toString())
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].attemptId").value(attemptS2Exam2Id.toString()));

        mockMvc.perform(get("/api/v1/teacher/grading/queue")
                        .param("courseId", courseA1Id.toString())
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(2));

        mockMvc.perform(get("/api/v1/teacher/grading/queue")
                        .param("studentId", student1Id.toString())
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].attemptId").value(attemptS1Exam1Id.toString()));

        mockMvc.perform(get("/api/v1/teacher/grading/queue")
                        .param("studentQuery", "فاطمة")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(2));

        // 3. Paging verification (page 0 size 2 -> 2 items; page 1 size 2 -> 1 item)
        mockMvc.perform(get("/api/v1/teacher/grading/queue")
                        .param("page", "0")
                        .param("size", "2")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(2)))
                .andExpect(jsonPath("$.data.totalElements").value(3))
                .andExpect(jsonPath("$.data.totalPages").value(2));

        mockMvc.perform(get("/api/v1/teacher/grading/queue")
                        .param("page", "1")
                        .param("size", "2")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(1)));

        // 4. Moderator A1 (with ESSAY_GRADE) CAN access queue & attempt workbench detail
        mockMvc.perform(get("/api/v1/teacher/grading/queue")
                        .header("Authorization", "Bearer " + modAWithEssayGradeToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(3));

        mockMvc.perform(get("/api/v1/teacher/grading/attempts/" + attemptS1Exam1Id)
                        .header("Authorization", "Bearer " + modAWithEssayGradeToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.attemptId").value(attemptS1Exam1Id.toString()))
                .andExpect(jsonPath("$.data.autoScore").value(2.50))
                .andExpect(jsonPath("$.data.autoMaxScore").value(2.50))
                .andExpect(jsonPath("$.data.manualMaxScore").value(7.50))
                .andExpect(jsonPath("$.data.maxScore").value(10.00))
                .andExpect(jsonPath("$.data.finalScore").doesNotExist())
                .andExpect(jsonPath("$.data.essayAnswers", hasSize(2)))
                .andExpect(jsonPath("$.data.essayAnswers[0].studentAnswerText").value("VB = I(R+r)"))
                .andExpect(jsonPath("$.data.essayAnswers[0].pending").value(true));

        // 5. Moderator A2 (NO ESSAY_GRADE permission) -> 403 Forbidden on ALL grading endpoints
        mockMvc.perform(get("/api/v1/teacher/grading/queue")
                        .header("Authorization", "Bearer " + modANoEssayGradeToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/teacher/grading/attempts/" + attemptS1Exam1Id)
                        .header("Authorization", "Bearer " + modANoEssayGradeToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/v1/teacher/grading/attempts/" + attemptS1Exam1Id + "/questions/" + exam1Essay1QId)
                        .header("Authorization", "Bearer " + modANoEssayGradeToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new GradeEssayAnswerRequest(new BigDecimal("3.00"), "محاولة غير مصرح بها", null))))
                .andExpect(status().isForbidden());

        // 6. Student & Support -> 403 Forbidden
        mockMvc.perform(get("/api/v1/teacher/grading/queue")
                        .header("Authorization", "Bearer " + student1Token))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/teacher/grading/queue")
                        .header("Authorization", "Bearer " + supportToken))
                .andExpect(status().isForbidden());

        // 7. Tenant B (Teacher B & Moderator B with FULL bundle) see 0 items & get 404 anti-IDOR on direct IDs
        mockMvc.perform(get("/api/v1/teacher/grading/queue")
                        .header("Authorization", "Bearer " + teacherBToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(0));

        mockMvc.perform(get("/api/v1/teacher/grading/queue")
                        .param("courseId", courseA1Id.toString())
                        .header("Authorization", "Bearer " + teacherBToken))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/v1/teacher/grading/attempts/" + attemptS1Exam1Id)
                        .header("Authorization", "Bearer " + modBToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("GRD-001"));
    }

    @Test
    @Order(2)
    @DisplayName("GRD-002: Validation guards — max marks exceeded, negative score, non-essay question, IN_PROGRESS attempt, and stale version")
    void test02_ValidationGuardsForManualGrading() throws Exception {
        // 1. Score exceeding question maxMarks (3.51 > 3.50) -> 400 GRD-003
        mockMvc.perform(put("/api/v1/teacher/grading/attempts/" + attemptS1Exam1Id + "/questions/" + exam1Essay1QId)
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new GradeEssayAnswerRequest(new BigDecimal("3.51"), "تجاوز الدرجة", null))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("GRD-003"));

        // 2. Negative score -> 400 validation failed
        mockMvc.perform(put("/api/v1/teacher/grading/attempts/" + attemptS1Exam1Id + "/questions/" + exam1Essay1QId)
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new GradeEssayAnswerRequest(new BigDecimal("-0.50"), "سالب", null))))
                .andExpect(status().isBadRequest());

        // 3. Attempting to manually grade an objective MCQ question -> 400 GRD-004
        mockMvc.perform(put("/api/v1/teacher/grading/attempts/" + attemptS1Exam1Id + "/questions/" + exam1McqQId)
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new GradeEssayAnswerRequest(new BigDecimal("2.50"), "سؤال اختياري", null))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("GRD-004"));

        // 4. Non-existent question ID -> 404 GRD-002
        mockMvc.perform(put("/api/v1/teacher/grading/attempts/" + attemptS1Exam1Id + "/questions/99999999")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new GradeEssayAnswerRequest(new BigDecimal("1.00"), null, null))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("GRD-002"));

        // 5. Attempting to grade an IN_PROGRESS attempt -> 400 GRD-005
        mockMvc.perform(put("/api/v1/teacher/grading/attempts/" + attemptInProgressId + "/questions/" + exam2EssayQId)
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new GradeEssayAnswerRequest(new BigDecimal("2.00"), null, null))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("GRD-005"));

        // 6. Stale expectedVersion -> 409 CONCURRENCY_CONFLICT (BIZ-001)
        mockMvc.perform(put("/api/v1/teacher/grading/attempts/" + attemptS1Exam1Id + "/questions/" + exam1Essay1QId)
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new GradeEssayAnswerRequest(new BigDecimal("2.00"), null, 999L))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BIZ-001"));
    }

    @Test
    @Order(3)
    @DisplayName("GRD-002 & GRD-003: Partial grading keeps PENDING_MANUAL + null finalScore; idempotency & duplicate guard; final essay completes GRADED with exact rounding")
    void test03_PartialThenFinalManualGradingIdempotencyAndStudentResult() throws Exception {
        // 1. Moderator A1 grades Essay 1 (2.755 -> HALF_UP 2.76 / 3.50)
        MvcResult grade1Res = mockMvc.perform(put("/api/v1/teacher/grading/attempts/" + attemptS1Exam1Id + "/questions/" + exam1Essay1QId)
                        .header("Authorization", "Bearer " + modAWithEssayGradeToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new GradeEssayAnswerRequest(
                                new BigDecimal("2.755"), "  إجابة جيدة ينقصها توضيح المقاومة الداخلية  ", null))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.awardedScore").value(2.76))
                .andExpect(jsonPath("$.data.questionMaxMarks").value(3.50))
                .andExpect(jsonPath("$.data.correct").value(false))
                .andExpect(jsonPath("$.data.feedback").value("إجابة جيدة ينقصها توضيح المقاومة الداخلية"))
                .andExpect(jsonPath("$.data.gradedBy").value(modAWithEssayGradeId.toString()))
                .andExpect(jsonPath("$.data.gradedAt").exists())
                .andExpect(jsonPath("$.data.attemptStatus").value("PENDING_MANUAL"))
                .andExpect(jsonPath("$.data.autoScore").value(2.50))
                .andExpect(jsonPath("$.data.manualScore").value(2.76))
                .andExpect(jsonPath("$.data.finalScore").doesNotExist())
                .andExpect(jsonPath("$.data.maxScore").value(10.00))
                .andExpect(jsonPath("$.data.pendingEssayCount").value(1))
                .andExpect(jsonPath("$.data.idempotentReplay").value(false))
                .andReturn();
        long versionAfterEssay1 = objectMapper.readTree(grade1Res.getResponse().getContentAsString()).at("/data/scoreVersion").asLong();

        // Verify Student 1 result STILL does NOT announce an incomplete finalScore (GRD-003 DoD)
        mockMvc.perform(get("/api/v1/student/courses/" + courseA1Id + "/assessments/" + exam1Id + "/attempts/" + attemptS1Exam1Id + "/result")
                        .header("Authorization", "Bearer " + student1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING_MANUAL"))
                .andExpect(jsonPath("$.data.finalScore").doesNotExist());

        // 2. Idempotent Replay: re-submitting identical score & feedback returns 200 idempotentReplay=true without version bump
        Integer auditCountBeforeReplay = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE entity_id = ? AND action = 'ESSAY_ANSWER_GRADED'",
                Integer.class, attemptS1Exam1Id.toString());

        mockMvc.perform(put("/api/v1/teacher/grading/attempts/" + attemptS1Exam1Id + "/questions/" + exam1Essay1QId)
                        .header("Authorization", "Bearer " + modAWithEssayGradeToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new GradeEssayAnswerRequest(
                                new BigDecimal("2.76"), "إجابة جيدة ينقصها توضيح المقاومة الداخلية", null))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.idempotentReplay").value(true))
                .andExpect(jsonPath("$.data.scoreVersion").value(versionAfterEssay1))
                .andExpect(jsonPath("$.data.attemptStatus").value("PENDING_MANUAL"));

        Integer auditCountAfterReplay = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE entity_id = ? AND action = 'ESSAY_ANSWER_GRADED'",
                Integer.class, attemptS1Exam1Id.toString());
        assertThat(auditCountAfterReplay).isEqualTo(auditCountBeforeReplay);

        // 3. Conflicting duplicate grade on already-graded essay -> 409 GRD-006
        mockMvc.perform(put("/api/v1/teacher/grading/attempts/" + attemptS1Exam1Id + "/questions/" + exam1Essay1QId)
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new GradeEssayAnswerRequest(
                                new BigDecimal("3.00"), "تغيير الدرجة", null))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("GRD-006"));

        // 4. Teacher A grades Essay 2 (4.00 / 4.00) with optimistic expectedVersion -> completes attempt to GRADED!
        mockMvc.perform(put("/api/v1/teacher/grading/attempts/" + attemptS1Exam1Id + "/questions/" + exam1Essay2QId)
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new GradeEssayAnswerRequest(
                                new BigDecimal("4.00"), "ممتاز يا بطل", versionAfterEssay1))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.awardedScore").value(4.00))
                .andExpect(jsonPath("$.data.correct").value(true))
                .andExpect(jsonPath("$.data.gradedBy").value(teacherAId.toString()))
                .andExpect(jsonPath("$.data.attemptStatus").value("GRADED"))
                .andExpect(jsonPath("$.data.autoScore").value(2.50))
                .andExpect(jsonPath("$.data.manualScore").value(6.76))
                .andExpect(jsonPath("$.data.finalScore").value(9.26))
                .andExpect(jsonPath("$.data.maxScore").value(10.00))
                .andExpect(jsonPath("$.data.percentage").value(92.60))
                .andExpect(jsonPath("$.data.pendingEssayCount").value(0))
                .andExpect(jsonPath("$.data.scoreVersion").value(versionAfterEssay1 + 1))
                .andExpect(jsonPath("$.data.idempotentReplay").value(false));

        // 5. Verify DB state + audit completion event + removed from pending queue
        Map<String, Object> attemptRow = jdbcTemplate.queryForMap(
                "SELECT status, auto_score, manual_score, final_score, version FROM exam_attempts WHERE id = ?",
                attemptS1Exam1Id);
        assertThat(attemptRow.get("status")).isEqualTo("GRADED");
        assertThat((BigDecimal) attemptRow.get("auto_score")).isEqualByComparingTo("2.50");
        assertThat((BigDecimal) attemptRow.get("manual_score")).isEqualByComparingTo("6.76");
        assertThat((BigDecimal) attemptRow.get("final_score")).isEqualByComparingTo("9.26");
        assertThat(((Number) attemptRow.get("version")).longValue()).isEqualTo(versionAfterEssay1 + 1);

        Integer completedAuditCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE entity_id = ? AND action = 'ATTEMPT_MANUAL_GRADING_COMPLETED'",
                Integer.class, attemptS1Exam1Id.toString());
        assertThat(completedAuditCount).isEqualTo(1);

        // Queue now has 2 remaining PENDING_MANUAL attempts (attemptS1Exam1Id disappeared!)
        mockMvc.perform(get("/api/v1/teacher/grading/queue")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(2));

        // 6. Student 1 result endpoint immediately reflects GRADED status, manualScore, finalScore, and essay feedback!
        mockMvc.perform(get("/api/v1/student/courses/" + courseA1Id + "/assessments/" + exam1Id + "/attempts/" + attemptS1Exam1Id + "/result")
                        .header("Authorization", "Bearer " + student1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("GRADED"))
                .andExpect(jsonPath("$.data.autoScore").value(2.50))
                .andExpect(jsonPath("$.data.manualScore").value(6.76))
                .andExpect(jsonPath("$.data.finalScore").value(9.26))
                .andExpect(jsonPath("$.data.questions[1].awardedScore").value(2.76))
                .andExpect(jsonPath("$.data.questions[1].feedback").value("إجابة جيدة ينقصها توضيح المقاومة الداخلية"))
                .andExpect(jsonPath("$.data.questions[2].awardedScore").value(4.00))
                .andExpect(jsonPath("$.data.questions[2].feedback").value("ممتاز يا بطل"));
    }

    @Test
    @Order(4)
    @DisplayName("GRD-002 & GRD-003: Atomic batch grading rollback safety + real 2-thread concurrent essay grading race on PG 18.6")
    void test04_AtomicBatchGradingAndConcurrentTwoGraderRace() throws Exception {
        // 1. Batch rollback safety: 1 valid essay + 1 over-max essay -> 400 GRD-003 and ZERO DB mutation
        BatchGradeEssayAnswersRequest invalidBatch = new BatchGradeEssayAnswersRequest(
                List.of(
                        new BatchGradeEssayAnswersRequest.Item(exam1Essay1QId, new BigDecimal("3.00"), "صالح"),
                        new BatchGradeEssayAnswersRequest.Item(exam1Essay2QId, new BigDecimal("9.99"), "متجاوز الحد")
                ),
                null
        );
        mockMvc.perform(post("/api/v1/teacher/grading/attempts/" + attemptS2Exam1Id + "/grade-essays")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalidBatch)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("GRD-003"));

        BigDecimal essay1ScoreAfterRollback = jdbcTemplate.queryForObject(
                "SELECT score FROM attempt_answers WHERE attempt_id = ? AND exam_question_id = ?",
                BigDecimal.class, attemptS2Exam1Id, exam1Essay1QId);
        assertThat(essay1ScoreAfterRollback).isNull();

        // 2. Real 2-thread concurrency test on attemptS2Exam1Id:
        // Teacher A grades Essay 1 (3.25) AND Moderator A1 grades Essay 2 (3.75) simultaneously!
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Integer> f1 = pool.submit(() -> {
                ready.countDown();
                go.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(put("/api/v1/teacher/grading/attempts/" + attemptS2Exam1Id + "/questions/" + exam1Essay1QId)
                                .header("Authorization", "Bearer " + teacherAToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new GradeEssayAnswerRequest(new BigDecimal("3.25"), "تقييم 1", null))))
                        .andReturn().getResponse().getStatus();
            });
            Future<Integer> f2 = pool.submit(() -> {
                ready.countDown();
                go.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(put("/api/v1/teacher/grading/attempts/" + attemptS2Exam1Id + "/questions/" + exam1Essay2QId)
                                .header("Authorization", "Bearer " + modAWithEssayGradeToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new GradeEssayAnswerRequest(new BigDecimal("3.75"), "تقييم 2", null))))
                        .andReturn().getResponse().getStatus();
            });

            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            go.countDown();

            assertThat(f1.get(15, TimeUnit.SECONDS)).isEqualTo(200);
            assertThat(f2.get(15, TimeUnit.SECONDS)).isEqualTo(200);
        } finally {
            pool.shutdownNow();
        }

        // Verify PostgreSQL row-level FOR UPDATE serialized both graders cleanly with exact totals
        Map<String, Object> racedRow = jdbcTemplate.queryForMap(
                "SELECT status, auto_score, manual_score, final_score FROM exam_attempts WHERE id = ?",
                attemptS2Exam1Id);
        assertThat(racedRow.get("status")).isEqualTo("GRADED");
        assertThat((BigDecimal) racedRow.get("auto_score")).isEqualByComparingTo("2.50");
        assertThat((BigDecimal) racedRow.get("manual_score")).isEqualByComparingTo("7.00"); // 3.25 + 3.75
        assertThat((BigDecimal) racedRow.get("final_score")).isEqualByComparingTo("9.50"); // 2.50 + 7.00

        // 3. Valid Batch grading on Student 2 Exam 2 (auto=2.00 + essay=2.335 -> 2.34 => final=4.34 / 5.00 = 86.80%) + idempotent replay
        BatchGradeEssayAnswersRequest validBatch = new BatchGradeEssayAnswersRequest(
                List.of(new BatchGradeEssayAnswersRequest.Item(exam2EssayQId, new BigDecimal("2.335"), "مجهود ممتاز")),
                null
        );
        mockMvc.perform(post("/api/v1/teacher/grading/attempts/" + attemptS2Exam2Id + "/grade-essays")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validBatch)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.attemptStatus").value("GRADED"))
                .andExpect(jsonPath("$.data.autoScore").value(2.00))
                .andExpect(jsonPath("$.data.manualScore").value(2.34))
                .andExpect(jsonPath("$.data.finalScore").value(4.34))
                .andExpect(jsonPath("$.data.maxScore").value(5.00))
                .andExpect(jsonPath("$.data.percentage").value(86.80))
                .andExpect(jsonPath("$.data.idempotentReplay").value(false));

        // Re-sending identical batch -> idempotentReplay = true
        mockMvc.perform(post("/api/v1/teacher/grading/attempts/" + attemptS2Exam2Id + "/grade-essays")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validBatch)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.idempotentReplay").value(true))
                .andExpect(jsonPath("$.data.finalScore").value(4.34));

        // Queue is now completely empty (0 pending manual attempts remaining!)
        mockMvc.perform(get("/api/v1/teacher/grading/queue")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(0));
    }

    // ==================== Fixture Helpers ====================

    private record CourseAndLesson(UUID courseId, UUID lessonId) {}
    private record QuestionConfig(UUID questionId, BigDecimal marks) {}
    private record StartedAttempt(UUID attemptId, Long mcqQuestionId, List<Long> essayQuestionIds) {}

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
                "الكهربية", "فيزياء", QuestionDifficulty.MEDIUM, List.of("فيزياء"), options);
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
        UUID examId = UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/id").asText());

        List<AddExamQuestionRequest> items = new ArrayList<>();
        for (int i = 0; i < questions.size(); i++) {
            items.add(new AddExamQuestionRequest(questions.get(i).questionId(), questions.get(i).marks(), i));
        }
        mockMvc.perform(post("/api/v1/teacher/assessments/" + examId + "/questions/batch")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new BatchAddExamQuestionsRequest(items))))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/teacher/assessments/" + examId + "/publish")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk());

        return examId;
    }

    private StartedAttempt startAndSubmitMixedAttempt(
            String studentToken,
            UUID cid,
            UUID examId,
            boolean answerMcqCorrectly,
            String essay1Text,
            String essay2Text) throws Exception {
        MvcResult startRes = mockMvc.perform(post("/api/v1/student/courses/" + cid + "/assessments/" + examId + "/attempts/start")
                        .header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode data = objectMapper.readTree(startRes.getResponse().getContentAsString()).at("/data");
        UUID attemptId = UUID.fromString(data.at("/attemptId").asText());

        Long mcqId = null;
        List<Long> essayIds = new ArrayList<>();
        List<AutosaveAnswerItem> answers = new ArrayList<>();

        int essayIdx = 0;
        for (JsonNode q : data.at("/questions")) {
            long qId = q.at("/id").asLong();
            String type = q.at("/type").asText();
            if ("ESSAY".equals(type)) {
                essayIds.add(qId);
                String text = essayIdx == 0 ? essay1Text : essay2Text;
                answers.add(new AutosaveAnswerItem(qId, List.of(), text, null, 1L));
                essayIdx++;
            } else {
                mcqId = qId;
                Long optId = jdbcTemplate.queryForObject(
                        "SELECT id FROM exam_question_options WHERE exam_question_id = ? AND is_correct = ?",
                        Long.class, qId, answerMcqCorrectly);
                answers.add(new AutosaveAnswerItem(qId, List.of(optId), null, null, 1L));
            }
        }

        mockMvc.perform(post("/api/v1/student/courses/" + cid + "/assessments/" + examId + "/attempts/" + attemptId + "/submit")
                        .header("Authorization", "Bearer " + studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SubmitExamAttemptRequest(answers))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING_MANUAL"));

        return new StartedAttempt(attemptId, mcqId, essayIds);
    }

    private String loginAndGetToken(String phone, String password) throws Exception {
        String body = String.format("{\"phone\":\"%s\",\"password\":\"%s\"}", phone, password);
        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/accessToken/accessToken").asText();
    }
}
