package com.elsaidi.TalebSaidi.assessment.api;

import com.elsaidi.TalebSaidi.assessment.application.AssessmentManagementService;
import com.elsaidi.TalebSaidi.assessment.application.ExamAttemptService;
import com.elsaidi.TalebSaidi.assessment.application.ExamAttemptSubmissionService;
import com.elsaidi.TalebSaidi.assessment.domain.ExamResultPolicy;
import com.elsaidi.TalebSaidi.assessment.domain.ExplanationPolicy;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionDifficulty;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionType;
import com.elsaidi.TalebSaidi.catalog.api.CreateCourseRequest;
import com.elsaidi.TalebSaidi.catalog.api.CreateLessonRequest;
import com.elsaidi.TalebSaidi.catalog.api.CreateSectionRequest;
import com.elsaidi.TalebSaidi.catalog.domain.CourseGradeLevel;
import com.elsaidi.TalebSaidi.common.security.PlatformRoles;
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
import com.elsaidi.TalebSaidi.teacherspace.api.CreateTeacherSpaceRequest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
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
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end integration tests on real PostgreSQL 18.6 for:
 * <ul>
 *   <li><strong>ASM-013:</strong> Server-side automated grading engine for MCQ_SINGLE, MCQ_MULTI, TRUE_FALSE,
 *       and ESSAY pending manual status routing.</li>
 *   <li><strong>ASM-014:</strong> Result disclosure policies (IMMEDIATE, AFTER_CLOSE, MANUAL), teacher release
 *       results workflow, and explanation visibility policies.</li>
 * </ul>
 */
@SpringBootTest
@EnabledIf("com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer#isAvailable")
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=none",
        "app.assessment.deadline-grace-seconds=5",
        "app.assessment.disconnect-timeout-seconds=60"
})
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class AutoGradingAndResultDisclosureIntegrationTest {

    private static Postgres18TestServer postgres;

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
    static void configureDatasource(DynamicPropertyRegistry registry) {
        if (postgres != null) {
            registry.add("spring.datasource.url", postgres::getJdbcUrl);
            registry.add("spring.datasource.username", postgres::getUsername);
            registry.add("spring.datasource.password", postgres::getPassword);
        }
    }

    @Autowired
    private WebApplicationContext context;
    @Autowired
    private UserLifecycleService userLifecycleService;
    @Autowired
    private PasswordHashService passwordHashService;
    @Autowired
    private EnrollmentRepository enrollmentRepository;
    @Autowired
    private VideoAssetRepository videoAssetRepository;
    @Autowired
    private ExamAttemptService examAttemptService;
    @Autowired
    private ExamAttemptSubmissionService submissionService;
    @Autowired
    private AssessmentManagementService assessmentManagementService;
    @Autowired
    private RateLimitStore rateLimitStore;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

    private static boolean fixtureReady = false;
    private static UUID teacherId;
    private static String teacherToken;
    private static UUID courseId;
    private static UUID lessonId;
    private static UUID studentAId;
    private static String studentAToken;
    private static UUID studentBId;
    private static String studentBToken;

    private static UUID mcqSingleQId;
    private static UUID mcqMultiQId;
    private static UUID trueFalseQId;
    private static UUID essayQId;
    private static UUID explanationNeverQId;

    @BeforeEach
    void setUp() throws Exception {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        rateLimitStore.resetLocalCounters();

        if (!fixtureReady) {
            String runId = String.format(Locale.ROOT, "%06d", Math.abs(UUID.randomUUID().hashCode() % 900000) + 100000);
            String pass = "Password123!";
            String hash = passwordHashService.hash(pass);

            // 1. Create Admin & Teacher
            userLifecycleService.createAccount("010" + runId + "01", "grd-admin-" + runId + "@test.com", hash, "Super Admin", UserRole.SUPER_ADMIN, true);
            String adminToken = loginAndGetToken("010" + runId + "01", pass);

            UserAccountView t = userLifecycleService.createAccount("010" + runId + "02", "grd-t-" + runId + "@test.com", hash, "أستاذ الكيمياء", UserRole.TEACHER, true);
            teacherId = t.id();
            teacherToken = loginAndGetToken("010" + runId + "02", pass);

            mockMvc.perform(post("/api/v1/admin/teachers")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                    teacherId, "مستر الكيمياء", "chem-grd-" + runId, "كيمياء", "نبذة", 5000, 10))))
                    .andExpect(status().isCreated());

            // 2. Create Course, Section, Lesson and Publish
            MvcResult cRes = mockMvc.perform(post("/api/v1/teacher/courses")
                            .header("Authorization", "Bearer " + teacherToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateCourseRequest(
                                    "كيمياء عضوية 3ث", "chem-grd-" + runId, "شرح الكيمياء", CourseGradeLevel.SEC_3, "covers/chem.jpg", 18000, "EGP"))))
                    .andExpect(status().isCreated())
                    .andReturn();
            courseId = UUID.fromString(objectMapper.readTree(cRes.getResponse().getContentAsString()).at("/data/id").asText());

            MvcResult sRes = mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/sections")
                            .header("Authorization", "Bearer " + teacherToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateSectionRequest("الباب الأول", 0))))
                    .andExpect(status().isCreated())
                    .andReturn();
            UUID sectionId = UUID.fromString(objectMapper.readTree(sRes.getResponse().getContentAsString()).at("/data/id").asText());

            VideoAsset va = VideoAsset.createPendingUpload(UUID.randomUUID(), teacherId, "mock", "mock-grd-" + runId, "فيديو", teacherId);
            va.markReady(900);
            va = videoAssetRepository.saveAndFlush(va);

            MvcResult lRes = mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/sections/" + sectionId + "/lessons")
                            .header("Authorization", "Bearer " + teacherToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateLessonRequest("الكيمياء العضوية", "مقدمة", 0, false, 5, va.getId()))))
                    .andExpect(status().isCreated())
                    .andReturn();
            lessonId = UUID.fromString(objectMapper.readTree(lRes.getResponse().getContentAsString()).at("/data/id").asText());

            mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/lessons/" + lessonId + "/submit").header("Authorization", "Bearer " + teacherToken)).andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/lessons/" + lessonId + "/approve").header("Authorization", "Bearer " + teacherToken)).andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/lessons/" + lessonId + "/publish").header("Authorization", "Bearer " + teacherToken)).andExpect(status().isOk());

            mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/submit").header("Authorization", "Bearer " + teacherToken)).andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/approve").header("Authorization", "Bearer " + teacherToken)).andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/publish").header("Authorization", "Bearer " + teacherToken)).andExpect(status().isOk());

            // 3. Create Students
            UserAccountView sa = userLifecycleService.createAccount("010" + runId + "11", "studentA-" + runId + "@test.com", hash, "أحمد محمود", UserRole.STUDENT, true);
            studentAId = sa.id();
            studentAToken = loginAndGetToken("010" + runId + "11", pass);
            enrollmentRepository.saveAndFlush(Enrollment.createOpenEnded(studentAId, courseId, EnrollmentSource.CODE));

            UserAccountView sb = userLifecycleService.createAccount("010" + runId + "12", "studentB-" + runId + "@test.com", hash, "محمود سيد", UserRole.STUDENT, true);
            studentBId = sb.id();
            studentBToken = loginAndGetToken("010" + runId + "12", pass);
            enrollmentRepository.saveAndFlush(Enrollment.createOpenEnded(studentBId, courseId, EnrollmentSource.CODE));

            // 4. Create Question Bank items
            mcqSingleQId = createBankQuestion(QuestionType.MCQ_SINGLE, "ما هو الغاز الناتج من تفاعل الصوديوم مع الماء؟",
                    "يتصاعد غاز الهيدروجين الذي يشتعل بفرقعة", ExplanationPolicy.AFTER_SUBMISSION, new BigDecimal("2.50"),
                    List.of(new QuestionOptionRequest("الهيدروجين H2", true, 0), new QuestionOptionRequest("الأكسجين O2", false, 1)));

            mcqMultiQId = createBankQuestion(QuestionType.MCQ_MULTI, "أي من التالي من الفلزات القلوية؟",
                    "الليثيوم والصوديوم عناصر المجموعة الأولى", ExplanationPolicy.AFTER_RESULTS_RELEASE, new BigDecimal("3.50"),
                    List.of(new QuestionOptionRequest("الصوديوم Na", true, 0), new QuestionOptionRequest("الليثيوم Li", true, 1), new QuestionOptionRequest("الحديد Fe", false, 2)));

            trueFalseQId = createBankQuestion(QuestionType.TRUE_FALSE, "الماء مركب قطبي؟",
                    "الماء مركب قطبي بسبب فرق السالبية الكهربية", ExplanationPolicy.AFTER_SUBMISSION, new BigDecimal("2.00"),
                    List.of(new QuestionOptionRequest("صح", true, 0), new QuestionOptionRequest("خطأ", false, 1)));

            essayQId = createBankQuestion(QuestionType.ESSAY, "اشرح دور العامل الحفاز في التفاعلات الكيميائية؟",
                    "نموذج إجابة المصحح: يقلل طاقة التنشيط ويزيد سرعة التفاعل", ExplanationPolicy.AFTER_RESULTS_RELEASE, new BigDecimal("5.00"),
                    List.of());

            explanationNeverQId = createBankQuestion(QuestionType.MCQ_SINGLE, "سؤال خاص بامتحان التصفية؟",
                    "شرح سري خاص بالمعلم فقط ولا يظهر للطلاب أبداً", ExplanationPolicy.NEVER, new BigDecimal("2.00"),
                    List.of(new QuestionOptionRequest("خيار صحيح", true, 0), new QuestionOptionRequest("خيار خاطئ", false, 1)));

            fixtureReady = true;
        }
    }

    @AfterEach
    void resetClock() {
        Clock sysClock = Clock.systemUTC();
        examAttemptService.setClock(sysClock);
        submissionService.setClock(sysClock);
        assessmentManagementService.setClock(sysClock);
    }

    @Test
    @Order(1)
    @DisplayName("ASM-013 & ASM-014: Objective Exam Auto-Grading & Immediate Result Disclosure (MCQ_SINGLE + MCQ_MULTI + TRUE_FALSE)")
    void test01_ImmediatePolicyAutoGradingAndFullResultDisclosure() throws Exception {
        UUID examId = createAndPublishAssessment(
                "واجب الكيمياء الموضوعي",
                ExamResultPolicy.IMMEDIATE,
                null, null, null,
                List.of(
                        new QuestionConfig(mcqSingleQId, new BigDecimal("2.50")),
                        new QuestionConfig(mcqMultiQId, new BigDecimal("3.50")),
                        new QuestionConfig(trueFalseQId, new BigDecimal("2.00"))
                )
        );

        // Student A starts attempt
        MvcResult startRes = mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/start")
                        .header("Authorization", "Bearer " + studentAToken))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode startData = objectMapper.readTree(startRes.getResponse().getContentAsString()).at("/data");
        UUID attemptId = UUID.fromString(startData.at("/attemptId").asText());

        Long q1Id = startData.at("/questions/0/id").asLong();
        Long q1OptCorrect = startData.at("/questions/0/options/0/id").asLong();

        Long q2Id = startData.at("/questions/1/id").asLong();
        Long q2OptCorrect1 = startData.at("/questions/1/options/0/id").asLong();
        Long q2OptCorrect2 = startData.at("/questions/1/options/1/id").asLong();

        Long q3Id = startData.at("/questions/2/id").asLong();
        Long q3OptWrong = startData.at("/questions/2/options/1/id").asLong(); // student chooses wrong option

        // Submit: q1 correct (+2.50), q2 correct (+3.50), q3 incorrect (0.00) -> total = 6.00
        SubmitExamAttemptRequest submitReq = new SubmitExamAttemptRequest(List.of(
                new AutosaveAnswerItem(q1Id, List.of(q1OptCorrect), null, null, 1L),
                new AutosaveAnswerItem(q2Id, List.of(q2OptCorrect1, q2OptCorrect2), null, null, 1L),
                new AutosaveAnswerItem(q3Id, List.of(q3OptWrong), null, null, 1L)
        ));

        mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/" + attemptId + "/submit")
                        .header("Authorization", "Bearer " + studentAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(submitReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("GRADED"))
                .andExpect(jsonPath("$.data.answeredQuestionCount").value(3));

        // Verify in PostgreSQL database
        Map<String, Object> attemptRow = jdbcTemplate.queryForMap(
                "SELECT auto_score, final_score, status FROM exam_attempts WHERE id = ?", attemptId);
        assertThat(((BigDecimal) attemptRow.get("auto_score"))).isEqualByComparingTo(new BigDecimal("6.00"));
        assertThat(((BigDecimal) attemptRow.get("final_score"))).isEqualByComparingTo(new BigDecimal("6.00"));
        assertThat(attemptRow.get("status")).isEqualTo("GRADED");

        List<Map<String, Object>> answerRows = jdbcTemplate.queryForList(
                "SELECT exam_question_id, is_correct, score FROM attempt_answers WHERE attempt_id = ? ORDER BY exam_question_id ASC", attemptId);
        assertThat(answerRows).hasSize(3);

        // Fetch Result endpoint
        mockMvc.perform(get("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/" + attemptId + "/result")
                        .header("Authorization", "Bearer " + studentAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resultsAvailable").value(true))
                .andExpect(jsonPath("$.data.autoScore").value(6.00))
                .andExpect(jsonPath("$.data.finalScore").value(6.00))
                .andExpect(jsonPath("$.data.totalMarks").value(8.00))
                .andExpect(jsonPath("$.data.status").value("GRADED"))
                .andExpect(jsonPath("$.data.questions", hasSize(3)))
                // Q1
                .andExpect(jsonPath("$.data.questions[0].awardedScore").value(2.50))
                .andExpect(jsonPath("$.data.questions[0].correct").value(true))
                .andExpect(jsonPath("$.data.questions[0].explanation").value("يتصاعد غاز الهيدروجين الذي يشتعل بفرقعة"))
                .andExpect(jsonPath("$.data.questions[0].options[0].correct").value(true))
                .andExpect(jsonPath("$.data.questions[0].options[1].correct").value(false))
                // Q2
                .andExpect(jsonPath("$.data.questions[1].awardedScore").value(3.50))
                .andExpect(jsonPath("$.data.questions[1].correct").value(true))
                // Q3
                .andExpect(jsonPath("$.data.questions[2].awardedScore").value(0.00))
                .andExpect(jsonPath("$.data.questions[2].correct").value(false));
    }

    @Test
    @Order(2)
    @DisplayName("ASM-013 & ASM-014: Mixed Exam with Essay triggers PENDING_MANUAL, leaves finalScore NULL, and shows autoScore")
    void test02_MixedExamEssayPendingManual() throws Exception {
        UUID examId = createAndPublishAssessment(
                "امتحان نصف الفصل المختلط",
                ExamResultPolicy.IMMEDIATE,
                null, null, null,
                List.of(
                        new QuestionConfig(mcqSingleQId, new BigDecimal("2.50")),
                        new QuestionConfig(essayQId, new BigDecimal("5.00"))
                ) // 2.50 MCQ + 5.00 Essay = 7.50 Total
        );

        MvcResult startRes = mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/start")
                        .header("Authorization", "Bearer " + studentAToken))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode startData = objectMapper.readTree(startRes.getResponse().getContentAsString()).at("/data");
        UUID attemptId = UUID.fromString(startData.at("/attemptId").asText());

        Long qMcqId = startData.at("/questions/0/id").asLong();
        Long optCorrect = startData.at("/questions/0/options/0/id").asLong();
        Long qEssayId = startData.at("/questions/1/id").asLong();

        SubmitExamAttemptRequest submitReq = new SubmitExamAttemptRequest(List.of(
                new AutosaveAnswerItem(qMcqId, List.of(optCorrect), null, null, 1L),
                new AutosaveAnswerItem(qEssayId, List.of(), "العامل الحفاز يقلل طاقة التنشيط", null, 1L)
        ));

        mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/" + attemptId + "/submit")
                        .header("Authorization", "Bearer " + studentAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(submitReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING_MANUAL"));

        // Verify in DB
        Map<String, Object> attemptRow = jdbcTemplate.queryForMap(
                "SELECT auto_score, final_score, status FROM exam_attempts WHERE id = ?", attemptId);
        assertThat(((BigDecimal) attemptRow.get("auto_score"))).isEqualByComparingTo(new BigDecimal("2.50"));
        assertThat(attemptRow.get("final_score")).isNull(); // Not finalized until Phase 10 (GRD)
        assertThat(attemptRow.get("status")).isEqualTo("PENDING_MANUAL");

        // Verify result endpoint
        mockMvc.perform(get("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/" + attemptId + "/result")
                        .header("Authorization", "Bearer " + studentAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resultsAvailable").value(true))
                .andExpect(jsonPath("$.data.status").value("PENDING_MANUAL"))
                .andExpect(jsonPath("$.data.autoScore").value(2.50))
                .andExpect(jsonPath("$.data.finalScore").doesNotExist())
                .andExpect(jsonPath("$.data.totalMarks").value(7.50))
                .andExpect(jsonPath("$.data.message").value("Objective questions auto-graded; manual grading of essay questions is pending"))
                .andExpect(jsonPath("$.data.questions[0].awardedScore").value(2.50))
                .andExpect(jsonPath("$.data.questions[0].correct").value(true))
                .andExpect(jsonPath("$.data.questions[1].awardedScore").doesNotExist())
                .andExpect(jsonPath("$.data.questions[1].correct").doesNotExist())
                .andExpect(jsonPath("$.data.questions[1].answerText").value("العامل الحفاز يقلل طاقة التنشيط"));
    }

    @Test
    @Order(3)
    @DisplayName("ASM-014: AFTER_CLOSE policy hides all results until exam window closes, then reveals full solutions")
    void test03_AfterClosePolicyHidesResultsUntilWindowCloses() throws Exception {
        Instant windowStart = Instant.parse("2027-01-01T10:00:00Z");
        Instant windowEnd = Instant.parse("2027-01-01T12:00:00Z");

        UUID examId = createAndPublishAssessment(
                "امتحان بعد الإغلاق",
                ExamResultPolicy.AFTER_CLOSE,
                windowStart, windowEnd, 60,
                List.of(new QuestionConfig(mcqSingleQId, new BigDecimal("2.50")))
        );

        // 1. Time is 10:15 UTC (inside window)
        Instant t1 = Instant.parse("2027-01-01T10:15:00Z");
        setSimulatedClock(t1);

        MvcResult startRes = mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/start")
                        .header("Authorization", "Bearer " + studentAToken))
                .andExpect(status().isCreated())
                .andReturn();
        UUID attemptId = UUID.fromString(objectMapper.readTree(startRes.getResponse().getContentAsString()).at("/data/attemptId").asText());
        Long qId = objectMapper.readTree(startRes.getResponse().getContentAsString()).at("/data/questions/0/id").asLong();
        Long optCorrect = jdbcTemplate.queryForObject(
                "SELECT id FROM exam_question_options WHERE exam_question_id = ? AND is_correct = true",
                Long.class, qId);

        // Submit at 10:15:30 UTC (within 60s disconnect timeout window)
        Instant t2 = Instant.parse("2027-01-01T10:15:30Z");
        setSimulatedClock(t2);

        mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/" + attemptId + "/submit")
                        .header("Authorization", "Bearer " + studentAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SubmitExamAttemptRequest(List.of(new AutosaveAnswerItem(qId, List.of(optCorrect), null, null, 1L))))))
                .andExpect(status().isOk());

        // 2. Query result at 10:25 UTC (still inside window) -> MUST BE REDACTED
        Instant t3 = Instant.parse("2027-01-01T10:25:00Z");
        setSimulatedClock(t3);

        mockMvc.perform(get("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/" + attemptId + "/result")
                        .header("Authorization", "Bearer " + studentAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resultsAvailable").value(false))
                .andExpect(jsonPath("$.data.autoScore").doesNotExist())
                .andExpect(jsonPath("$.data.finalScore").doesNotExist())
                .andExpect(jsonPath("$.data.questions", hasSize(0)))
                .andExpect(jsonPath("$.data.message").value("Assessment results and solution keys will be available after the assessment window closes at " + windowEnd));

        // 3. Move time to 12:00:01 UTC (window closed!) -> MUST BE REVEALED
        Instant t4 = Instant.parse("2027-01-01T12:00:01Z");
        setSimulatedClock(t4);

        mockMvc.perform(get("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/" + attemptId + "/result")
                        .header("Authorization", "Bearer " + studentAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resultsAvailable").value(true))
                .andExpect(jsonPath("$.data.autoScore").value(2.50))
                .andExpect(jsonPath("$.data.finalScore").value(2.50))
                .andExpect(jsonPath("$.data.questions", hasSize(1)))
                .andExpect(jsonPath("$.data.questions[0].correct").value(true))
                .andExpect(jsonPath("$.data.questions[0].awardedScore").value(2.50))
                .andExpect(jsonPath("$.data.questions[0].options[0].correct").value(true));
    }

    @Test
    @Order(4)
    @DisplayName("ASM-014: MANUAL policy hides results until teacher explicitly releases them via release-results endpoint")
    void test04_ManualPolicyHidesResultsUntilTeacherReleases() throws Exception {
        UUID examId = createAndPublishAssessment(
                "امتحان بنتيجة يدوية",
                ExamResultPolicy.MANUAL,
                null, null, null,
                List.of(new QuestionConfig(mcqSingleQId, new BigDecimal("2.50")))
        );

        MvcResult startRes = mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/start")
                        .header("Authorization", "Bearer " + studentAToken))
                .andExpect(status().isCreated())
                .andReturn();
        UUID attemptId = UUID.fromString(objectMapper.readTree(startRes.getResponse().getContentAsString()).at("/data/attemptId").asText());
        Long qId = objectMapper.readTree(startRes.getResponse().getContentAsString()).at("/data/questions/0/id").asLong();
        Long optCorrect = jdbcTemplate.queryForObject(
                "SELECT id FROM exam_question_options WHERE exam_question_id = ? AND is_correct = true",
                Long.class, qId);

        mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/" + attemptId + "/submit")
                        .header("Authorization", "Bearer " + studentAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SubmitExamAttemptRequest(List.of(new AutosaveAnswerItem(qId, List.of(optCorrect), null, null, 1L))))))
                .andExpect(status().isOk());

        // Query before release -> hidden
        mockMvc.perform(get("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/" + attemptId + "/result")
                        .header("Authorization", "Bearer " + studentAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resultsAvailable").value(false))
                .andExpect(jsonPath("$.data.questions", hasSize(0)))
                .andExpect(jsonPath("$.data.message").value("Assessment results are under review and have not been released by the instructor yet"));

        // Teacher explicitly releases results
        mockMvc.perform(post("/api/v1/teacher/assessments/" + examId + "/release-results")
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resultsReleasedAt").exists());

        // Query after release -> visible!
        mockMvc.perform(get("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/" + attemptId + "/result")
                        .header("Authorization", "Bearer " + studentAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resultsAvailable").value(true))
                .andExpect(jsonPath("$.data.autoScore").value(2.50))
                .andExpect(jsonPath("$.data.finalScore").value(2.50))
                .andExpect(jsonPath("$.data.questions", hasSize(1)))
                .andExpect(jsonPath("$.data.questions[0].correct").value(true));
    }

    @Test
    @Order(5)
    @DisplayName("ASM-014: Security Guards — IN_PROGRESS rejection, Student cross-tenant isolation, and ExplanationPolicy.NEVER redaction")
    void test05_SecurityGuardsAndExplanationPolicyNever() throws Exception {
        UUID examId = createAndPublishAssessment(
                "امتحان اختبار الأمان والشرح",
                ExamResultPolicy.IMMEDIATE,
                null, null, null,
                List.of(new QuestionConfig(explanationNeverQId, new BigDecimal("2.00")))
        );

        // 1. Attempt still IN_PROGRESS -> result endpoint rejects with 400 ASSESSMENT_STATE_INVALID
        MvcResult startRes = mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/start")
                        .header("Authorization", "Bearer " + studentAToken))
                .andExpect(status().isCreated())
                .andReturn();
        UUID attemptId = UUID.fromString(objectMapper.readTree(startRes.getResponse().getContentAsString()).at("/data/attemptId").asText());

        mockMvc.perform(get("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/" + attemptId + "/result")
                        .header("Authorization", "Bearer " + studentAToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ASM-005"));

        // Student submits
        mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/" + attemptId + "/submit")
                        .header("Authorization", "Bearer " + studentAToken))
                .andExpect(status().isOk());

        // 2. Student B tries to access Student A's attempt result -> 404 ATTEMPT_NOT_FOUND (no ID enumeration)
        mockMvc.perform(get("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/" + attemptId + "/result")
                        .header("Authorization", "Bearer " + studentBToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ASM-010"));

        // 3. Student A views result: Question has ExplanationPolicy.NEVER -> explanation is strictly NULL even after release
        mockMvc.perform(get("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/" + attemptId + "/result")
                        .header("Authorization", "Bearer " + studentAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resultsAvailable").value(true))
                .andExpect(jsonPath("$.data.questions[0].explanation").doesNotExist());
    }

    // ==================== Helper Methods ====================

    private record QuestionConfig(UUID questionId, BigDecimal marks) {}

    private void setSimulatedClock(Instant instant) {
        Clock fixed = Clock.fixed(instant, ZoneOffset.UTC);
        examAttemptService.setClock(fixed);
        submissionService.setClock(fixed);
        assessmentManagementService.setClock(fixed);
    }

    private UUID createBankQuestion(
            QuestionType type,
            String prompt,
            String explanation,
            ExplanationPolicy policy,
            BigDecimal marks,
            List<QuestionOptionRequest> options) throws Exception {
        CreateQuestionRequest req = new CreateQuestionRequest(
                type, prompt, null, marks, explanation, policy,
                "العضوية", "كيمياء", QuestionDifficulty.MEDIUM, List.of("كيمياء"), options);

        MvcResult res = mockMvc.perform(post("/api/v1/teacher/questions")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/id").asText());
    }

    private UUID createAndPublishAssessment(
            String title,
            ExamResultPolicy resultPolicy,
            Instant startsAt,
            Instant endsAt,
            Integer durationMin,
            List<QuestionConfig> questions) throws Exception {
        UUID examId;
        if (startsAt != null && endsAt != null && durationMin != null) {
            // Scheduled Exam
            CreateExamRequest examReq = new CreateExamRequest(
                    courseId, null, title, "تعليمات", startsAt, endsAt, durationMin, 3, resultPolicy, false, BigDecimal.ZERO);
            MvcResult res = mockMvc.perform(post("/api/v1/teacher/assessments/exams")
                            .header("Authorization", "Bearer " + teacherToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(examReq)))
                    .andExpect(status().isCreated())
                    .andReturn();
            examId = UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/id").asText());
        } else {
            // Lesson-linked Homework
            CreateHomeworkRequest hwReq = new CreateHomeworkRequest(
                    courseId, lessonId, title, "حل الواجب", startsAt, endsAt, durationMin, 3, resultPolicy, false, BigDecimal.ZERO);
            MvcResult res = mockMvc.perform(post("/api/v1/teacher/assessments/homeworks")
                            .header("Authorization", "Bearer " + teacherToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(hwReq)))
                    .andExpect(status().isCreated())
                    .andReturn();
            examId = UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/id").asText());
        }

        // Add questions via batch
        List<AddExamQuestionRequest> items = new ArrayList<>();
        for (int i = 0; i < questions.size(); i++) {
            QuestionConfig qc = questions.get(i);
            items.add(new AddExamQuestionRequest(qc.questionId(), qc.marks(), i));
        }
        mockMvc.perform(post("/api/v1/teacher/assessments/" + examId + "/questions/batch")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new BatchAddExamQuestionsRequest(items))))
                .andExpect(status().isCreated());

        // Publish assessment
        mockMvc.perform(post("/api/v1/teacher/assessments/" + examId + "/publish")
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isOk());

        return examId;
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
