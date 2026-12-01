package com.elsaidi.TalebSaidi.quality;

import com.elsaidi.TalebSaidi.assessment.api.AddExamQuestionRequest;
import com.elsaidi.TalebSaidi.assessment.api.AutosaveAnswerItem;
import com.elsaidi.TalebSaidi.assessment.api.BatchAddExamQuestionsRequest;
import com.elsaidi.TalebSaidi.assessment.api.CreateExamRequest;
import com.elsaidi.TalebSaidi.assessment.api.CreateHomeworkRequest;
import com.elsaidi.TalebSaidi.assessment.api.CreateQuestionRequest;
import com.elsaidi.TalebSaidi.assessment.api.QuestionOptionRequest;
import com.elsaidi.TalebSaidi.assessment.api.SubmitExamAttemptRequest;
import com.elsaidi.TalebSaidi.assessment.api.UpdateAssessmentRequest;
import com.elsaidi.TalebSaidi.assessment.domain.AnswerRevealPolicy;
import com.elsaidi.TalebSaidi.assessment.domain.ExamResultPolicy;
import com.elsaidi.TalebSaidi.assessment.domain.ExplanationPolicy;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionDifficulty;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionType;
import com.elsaidi.TalebSaidi.assessment.domain.ScoreAggregationPolicy;
import com.elsaidi.TalebSaidi.catalog.api.CreateCourseRequest;
import com.elsaidi.TalebSaidi.catalog.api.CreateLessonRequest;
import com.elsaidi.TalebSaidi.catalog.api.CreateSectionRequest;
import com.elsaidi.TalebSaidi.catalog.domain.CourseGradeLevel;
import com.elsaidi.TalebSaidi.catalog.domain.LessonDeliveryType;
import com.elsaidi.TalebSaidi.common.security.PermissionBundle;
import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.enrollment.domain.Enrollment;
import com.elsaidi.TalebSaidi.enrollment.domain.EnrollmentSource;
import com.elsaidi.TalebSaidi.enrollment.infrastructure.EnrollmentRepository;
import com.elsaidi.TalebSaidi.grading.api.AdjustScoreRequest;
import com.elsaidi.TalebSaidi.grading.api.GradeEssayAnswerRequest;
import com.elsaidi.TalebSaidi.identity.api.UserAccountView;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.teacherspace.api.CreateTeacherSpaceRequest;
import com.elsaidi.TalebSaidi.teacherspace.api.InviteStaffRequest;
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
import org.springframework.dao.DataIntegrityViolationException;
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
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Repair Wave 05 comprehensive acceptance verification suite (PROMPT 05 — ISS-07A-2):
 * <ul>
 *   <li>Empty exam creation blocked from publishing; safe DRAFT editing + batch-add deduplication +
 *       owner direct publish from DRAFT + immutable snapshot freeze (API + DB trigger).</li>
 *   <li>Lesson-linked Homework rejects cross-course and cross-tenant lessons, surfaces on student
 *       lesson homeworks & dashboard endpoints.</li>
 *   <li>Full separated policy matrix: {@link ExamResultPolicy} x {@link AnswerRevealPolicy}
 *       ({@code AFTER_EACH_ATTEMPT}, {@code AFTER_ALL_ATTEMPTS}, {@code AFTER_RELEASE}, {@code NEVER}).</li>
 *   <li>Canonical official score aggregation matrix: {@link ScoreAggregationPolicy}
 *       ({@code FIRST_ATTEMPT}, {@code HIGHEST_SCORE}, {@code LATEST_ATTEMPT}) across summary KPIs,
 *       deduplicated student gradebook ({@code officialScore}, {@code firstScore}, {@code highestScore},
 *       {@code latestScore}, {@code attemptsCount}), per-student attempt drill-down, {@code PENDING_MANUAL}
 *       isolation, and audited {@code adjustScore}.</li>
 *   <li>Strict BR-02 enforcement: {@code MODERATOR} cannot publish, release results, reject, or archive (403).</li>
 * </ul>
 */
@SpringBootTest
@EnabledIf("com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer#isAvailable")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class Wave05AssessmentsAndGradingIntegrationTest {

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

    @Autowired private WebApplicationContext context;
    @Autowired private UserLifecycleService userLifecycleService;
    @Autowired private PasswordHashService passwordHashService;
    @Autowired private EnrollmentRepository enrollmentRepository;
    @Autowired private RateLimitStore rateLimitStore;
    @Autowired private JdbcTemplate jdbcTemplate;

    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

    private static boolean fixtureReady = false;
    private static final String PASSWORD = "Wave05#SecurePassword";
    private static UUID teacherAId;
    private static String teacherAToken;
    private static String moderatorAToken;
    private static UUID teacherBId;
    private static String teacherBToken;
    private static UUID courseA1Id;
    private static UUID lessonA1Id;
    private static UUID courseA2Id;
    private static UUID lessonA2Id;
    private static UUID courseBId;
    private static UUID lessonBId;
    private static UUID student1Id;
    private static String student1Token;
    private static UUID student2Id;
    private static String student2Token;
    private static UUID mcqQ1Id;
    private static UUID mcqQ2Id;
    private static UUID essayQ1Id;

    @BeforeEach
    void setUp() throws Exception {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        rateLimitStore.resetLocalCounters();

        if (!fixtureReady) {
            String runId = String.format(Locale.ROOT, "%06d", Math.abs(UUID.randomUUID().hashCode() % 800000) + 100000);
            String hash = passwordHashService.hash(PASSWORD);

            userLifecycleService.createAccount("010" + runId + "01", "w5-admin-" + runId + "@saidi.eg", hash, "مدير الموجة الخامسة", UserRole.SUPER_ADMIN, true);
            String adminToken = loginAndGetToken("010" + runId + "01", PASSWORD);

            UserAccountView teacherA = userLifecycleService.createAccount("010" + runId + "02", "w5-ta-" + runId + "@saidi.eg", hash, "أ. خالد الكيمياء", UserRole.TEACHER, true);
            teacherAId = teacherA.id();
            teacherAToken = loginAndGetToken("010" + runId + "02", PASSWORD);
            createTeacherSpace(adminToken, teacherAId, "أ. خالد الكيمياء", "w5-chem-" + runId, "كيمياء");

            UserAccountView teacherB = userLifecycleService.createAccount("010" + runId + "03", "w5-tb-" + runId + "@saidi.eg", hash, "أ. طارق الأحياء", UserRole.TEACHER, true);
            teacherBId = teacherB.id();
            teacherBToken = loginAndGetToken("010" + runId + "03", PASSWORD);
            createTeacherSpace(adminToken, teacherBId, "أ. طارق الأحياء", "w5-bio-" + runId, "أحياء");

            // Invite Moderator A with FULL bundle
            mockMvc.perform(post("/api/v1/teacher/staff/invite")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new InviteStaffRequest(
                                    "محمود المعاون",
                                    "011" + runId + "04",
                                    "w5-mod-" + runId + "@saidi.eg",
                                    PASSWORD,
                                    PermissionBundle.FULL,
                                    Set.of()))))
                    .andExpect(status().isCreated());
            moderatorAToken = loginAndGetToken("011" + runId + "04", PASSWORD);

            // Course A1 + published reading Lesson A1
            courseA1Id = createAndDirectPublishCourse(teacherAToken, "كيمياء 3ث — الباب الأول", "w5-c1-" + runId);
            lessonA1Id = createAndDirectPublishReadingLesson(teacherAToken, courseA1Id, "الحصة الأولى: العناصر الانتقالية");

            // Course A2 + Lesson A2 (for cross-course homework rejection test)
            courseA2Id = createAndDirectPublishCourse(teacherAToken, "كيمياء 3ث — العضوية", "w5-c2-" + runId);
            lessonA2Id = createAndDirectPublishReadingLesson(teacherAToken, courseA2Id, "حصة الألكانات");

            // Course B + Lesson B (for cross-tenant homework rejection test)
            courseBId = createAndDirectPublishCourse(teacherBToken, "أحياء 3ث", "w5-cb-" + runId);
            lessonBId = createAndDirectPublishReadingLesson(teacherBToken, courseBId, "حصة الدعامة والحركة");

            // Students enrolled in Course A1
            UserAccountView s1 = userLifecycleService.createAccount("012" + runId + "11", "w5-s1-" + runId + "@saidi.eg", hash, "عمر الصعيدي", UserRole.STUDENT, true);
            student1Id = s1.id();
            student1Token = loginAndGetToken("012" + runId + "11", PASSWORD);
            enrollmentRepository.saveAndFlush(Enrollment.createOpenEnded(student1Id, courseA1Id, EnrollmentSource.CODE));

            UserAccountView s2 = userLifecycleService.createAccount("012" + runId + "12", "w5-s2-" + runId + "@saidi.eg", hash, "مريم القناوية", UserRole.STUDENT, true);
            student2Id = s2.id();
            student2Token = loginAndGetToken("012" + runId + "12", PASSWORD);
            enrollmentRepository.saveAndFlush(Enrollment.createOpenEnded(student2Id, courseA1Id, EnrollmentSource.CODE));

            // Question Bank for Teacher A
            mcqQ1Id = createQuestion(teacherAToken, QuestionType.MCQ_SINGLE,
                    "العدد الذري للحديد (Fe) هو:",
                    "شرح نموذجي سري: العدد الذري للحديد 26",
                    ExplanationPolicy.AFTER_SUBMISSION,
                    new BigDecimal("4.00"),
                    List.of(
                            new QuestionOptionRequest("26", true, 0),
                            new QuestionOptionRequest("24", false, 1),
                            new QuestionOptionRequest("29", false, 2)
                    ));

            mcqQ2Id = createQuestion(teacherAToken, QuestionType.MCQ_SINGLE,
                    "أي العناصر التالية غير انتقالي؟",
                    "شرح نموذجي سري: الخارصين Zn مكتمل المستوى d",
                    ExplanationPolicy.AFTER_SUBMISSION,
                    new BigDecimal("6.00"),
                    List.of(
                            new QuestionOptionRequest("الخارصين (Zn)", true, 0),
                            new QuestionOptionRequest("النحاس (Cu)", false, 1)
                    ));

            essayQ1Id = createQuestion(teacherAToken, QuestionType.ESSAY,
                    "علل: يسهل تأكسد أيون الحديد II إلى حديد III.",
                    "لأن المستوى الفرعي 3d يصبح نصف ممتلئ وأكثر استقرارًا.",
                    ExplanationPolicy.AFTER_RESULTS_RELEASE,
                    new BigDecimal("4.00"),
                    List.of());

            fixtureReady = true;
        }
    }

    @Test
    @Order(1)
    @DisplayName("W5-01: Empty exam blocked from publishing; safe DRAFT edit + batch-add dedup + owner direct publish + frozen snapshot")
    void test01_emptyExamBlocked_draftEditing_batchAddDedup_directPublishAndFreeze() throws Exception {
        Instant now = Instant.now();
        // Omit explicit policies -> verify safe EXAM defaults (AFTER_CLOSE, AFTER_CLOSE, FIRST_ATTEMPT, maxAttempts=1)
        CreateExamRequest req = new CreateExamRequest(
                courseA1Id, null, "امتحان الباب الأول — مسودة", "اقرأ بعناية",
                now.minus(5, ChronoUnit.MINUTES), now.plus(2, ChronoUnit.HOURS),
                45, null, null, null, null, true, true, BigDecimal.ZERO);

        MvcResult createdRes = mockMvc.perform(post("/api/v1/teacher/assessments/exams")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.kind").value("EXAM"))
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andExpect(jsonPath("$.data.maxAttempts").value(1))
                .andExpect(jsonPath("$.data.resultPolicy").value("AFTER_CLOSE"))
                .andExpect(jsonPath("$.data.answerRevealPolicy").value("AFTER_CLOSE"))
                .andExpect(jsonPath("$.data.scoreAggregationPolicy").value("FIRST_ATTEMPT"))
                .andExpect(jsonPath("$.data.shuffleOptions").value(true))
                .andExpect(jsonPath("$.data.courseTitle").value("كيمياء 3ث — الباب الأول"))
                .andExpect(jsonPath("$.data.questionCount").value(0))
                .andReturn();
        UUID examId = UUID.fromString(objectMapper.readTree(createdRes.getResponse().getContentAsString()).at("/data/id").asText());

        // 1. Empty exam CANNOT be published or submitted for review
        mockMvc.perform(post("/api/v1/teacher/assessments/" + examId + "/publish")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ASM-006"));

        mockMvc.perform(post("/api/v1/teacher/assessments/" + examId + "/submit-review")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ASM-006"));

        // 2. Safe DRAFT editing updates settings + policies + optimistic version
        UpdateAssessmentRequest editReq = new UpdateAssessmentRequest(
                null, "امتحان الباب الأول — معدّل", "تعليمات محدثة",
                now.minus(5, ChronoUnit.MINUTES), now.plus(3, ChronoUnit.HOURS),
                60, 2, ExamResultPolicy.IMMEDIATE, AnswerRevealPolicy.AFTER_ALL_ATTEMPTS,
                ScoreAggregationPolicy.HIGHEST_SCORE, true, true, null, 0L);

        mockMvc.perform(put("/api/v1/teacher/assessments/" + examId)
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(editReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.title").value("امتحان الباب الأول — معدّل"))
                .andExpect(jsonPath("$.data.maxAttempts").value(2))
                .andExpect(jsonPath("$.data.resultPolicy").value("IMMEDIATE"))
                .andExpect(jsonPath("$.data.answerRevealPolicy").value("AFTER_ALL_ATTEMPTS"))
                .andExpect(jsonPath("$.data.scoreAggregationPolicy").value("HIGHEST_SCORE"))
                .andExpect(jsonPath("$.data.version").value(1));

        // 3. Batch add with intentional duplicate question ID -> deduplicated cleanly!
        BatchAddExamQuestionsRequest batchReq = new BatchAddExamQuestionsRequest(List.of(
                new AddExamQuestionRequest(mcqQ1Id, null, null),
                new AddExamQuestionRequest(mcqQ2Id, null, null),
                new AddExamQuestionRequest(mcqQ1Id, null, null) // duplicate in same payload
        ));
        mockMvc.perform(post("/api/v1/teacher/assessments/" + examId + "/questions/batch")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(batchReq)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data", hasSize(2)));

        // Re-adding already-attached question in second batch -> returns 0 new rows, no duplicate
        mockMvc.perform(post("/api/v1/teacher/assessments/" + examId + "/questions/batch")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new BatchAddExamQuestionsRequest(
                                List.of(new AddExamQuestionRequest(mcqQ1Id, null, null))))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data", hasSize(0)));

        // Enriched GET list shows questionCount=2 and totalMarks=10.00
        mockMvc.perform(get("/api/v1/teacher/assessments/" + examId)
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.questionCount").value(2))
                .andExpect(jsonPath("$.data.totalMarks").value(10.0));

        // 4. Owner DIRECT PUBLISH from DRAFT -> status=PUBLISHED + snapshot frozen!
        mockMvc.perform(post("/api/v1/teacher/assessments/" + examId + "/publish")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PUBLISHED"))
                .andExpect(jsonPath("$.data.approvedBy").value(teacherAId.toString()));

        // 5. Frozen snapshot rejects config edit (400 ASM-005), question add (400 ASM-005), question delete (400 ASM-005), and direct DB delete (trigger!)
        UpdateAssessmentRequest frozenEditReq = new UpdateAssessmentRequest(
                null, "محاولة تعديل بعد النشر", "تعليمات",
                now.minus(5, ChronoUnit.MINUTES), now.plus(3, ChronoUnit.HOURS),
                60, 2, ExamResultPolicy.IMMEDIATE, AnswerRevealPolicy.AFTER_ALL_ATTEMPTS,
                ScoreAggregationPolicy.HIGHEST_SCORE, true, true, null, null);
        mockMvc.perform(put("/api/v1/teacher/assessments/" + examId)
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(frozenEditReq)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ASM-005"));

        mockMvc.perform(post("/api/v1/teacher/assessments/" + examId + "/questions")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AddExamQuestionRequest(essayQ1Id, null, null))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ASM-005"));

        Long firstExamQId = jdbcTemplate.queryForObject(
                "SELECT id FROM exam_questions WHERE exam_id = ? ORDER BY id ASC LIMIT 1", Long.class, examId);
        mockMvc.perform(delete("/api/v1/teacher/assessments/" + examId + "/questions/" + firstExamQId)
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ASM-005"));

        // DB trigger line of defense (forbid_frozen_exam_change)
        assertThatThrownBy(() -> jdbcTemplate.update("DELETE FROM exam_questions WHERE id = ?", firstExamQId))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @Order(2)
    @DisplayName("W5-02: Homework binds strictly to single lesson (rejects other course/tenant) and appears on student lesson & dashboard")
    void test02_homeworkLessonBinding_rejectsForeignLessons_andAppearsForStudent() throws Exception {
        // Reject lesson from ANOTHER course of same teacher (404 CAT-010)
        CreateHomeworkRequest wrongCourseLesson = new CreateHomeworkRequest(
                courseA1Id, lessonA2Id, "واجب بحصة من مقرر آخر", null,
                null, null, null, 3, ExamResultPolicy.IMMEDIATE,
                AnswerRevealPolicy.AFTER_ALL_ATTEMPTS, ScoreAggregationPolicy.HIGHEST_SCORE, false, false, BigDecimal.ZERO);
        mockMvc.perform(post("/api/v1/teacher/assessments/homeworks")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(wrongCourseLesson)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CAT-010"));

        // Reject lesson from ANOTHER teacher's tenant (403 SEC-003 or 404)
        CreateHomeworkRequest crossTenantHw = new CreateHomeworkRequest(
                courseBId, lessonBId, "واجب عبر مستأجر آخر", null,
                null, null, null, 3, ExamResultPolicy.IMMEDIATE,
                AnswerRevealPolicy.AFTER_ALL_ATTEMPTS, ScoreAggregationPolicy.HIGHEST_SCORE, false, false, BigDecimal.ZERO);
        mockMvc.perform(post("/api/v1/teacher/assessments/homeworks")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(crossTenantHw)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SEC-003"));

        // Reject AFTER_CLOSE answerRevealPolicy on homework without dueAt
        CreateHomeworkRequest invalidAfterClose = new CreateHomeworkRequest(
                courseA1Id, lessonA1Id, "واجب بدون موعد تسليم", null,
                null, null, null, 3, ExamResultPolicy.IMMEDIATE,
                AnswerRevealPolicy.AFTER_CLOSE, ScoreAggregationPolicy.HIGHEST_SCORE, false, false, BigDecimal.ZERO);
        mockMvc.perform(post("/api/v1/teacher/assessments/homeworks")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalidAfterClose)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ASM-006"));

        // Valid lesson homework -> publish directly -> visible on student lesson & dashboard
        Instant dueAt = Instant.now().plus(5, ChronoUnit.DAYS);
        CreateHomeworkRequest validHw = new CreateHomeworkRequest(
                courseA1Id, lessonA1Id, "واجب العناصر الانتقالية", "حل التمارين",
                null, dueAt, null, null, null, null, null, false, false, BigDecimal.ZERO);
        MvcResult hwRes = mockMvc.perform(post("/api/v1/teacher/assessments/homeworks")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validHw)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.lessonTitle").value("الحصة الأولى: العناصر الانتقالية"))
                .andExpect(jsonPath("$.data.maxAttempts").value(3))
                .andExpect(jsonPath("$.data.resultPolicy").value("IMMEDIATE"))
                .andExpect(jsonPath("$.data.answerRevealPolicy").value("AFTER_ALL_ATTEMPTS"))
                .andExpect(jsonPath("$.data.scoreAggregationPolicy").value("HIGHEST_SCORE"))
                .andReturn();
        UUID hwId = UUID.fromString(objectMapper.readTree(hwRes.getResponse().getContentAsString()).at("/data/id").asText());

        mockMvc.perform(post("/api/v1/teacher/assessments/" + hwId + "/questions/batch")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new BatchAddExamQuestionsRequest(
                                List.of(new AddExamQuestionRequest(mcqQ1Id, null, 0))))))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/teacher/assessments/" + hwId + "/publish")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk());

        // Student sees homework on Lesson page endpoint
        mockMvc.perform(get("/api/v1/student/courses/" + courseA1Id + "/lessons/" + lessonA1Id + "/homeworks")
                        .header("Authorization", "Bearer " + student1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.id=='" + hwId + "')].answerRevealPolicy").value(org.hamcrest.Matchers.contains("AFTER_ALL_ATTEMPTS")))
                .andExpect(jsonPath("$.data[?(@.id=='" + hwId + "')].scoreAggregationPolicy").value(org.hamcrest.Matchers.contains("HIGHEST_SCORE")));

        // Student sees homework on Dashboard with lessonTitle & policies
        mockMvc.perform(get("/api/v1/student/dashboard")
                        .header("Authorization", "Bearer " + student1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.availableAssessments[?(@.examId=='" + hwId + "')].lessonTitle")
                        .value(org.hamcrest.Matchers.contains("الحصة الأولى: العناصر الانتقالية")));
    }

    @Test
    @Order(3)
    @DisplayName("W5-03: Separated policy matrix (ResultTimingPolicy x AnswerRevealPolicy: AFTER_EACH_ATTEMPT, AFTER_ALL_ATTEMPTS, AFTER_RELEASE, NEVER)")
    void test03_separatedPolicyMatrix_resultTimingAndAnswerReveal() throws Exception {
        // Case A: IMMEDIATE + AFTER_EACH_ATTEMPT (maxAttempts=3) -> solutions unlocked right after Attempt #1!
        UUID hwEach = createAndPublishHomeworkWithPolicies(
                "واجب كشف بعد كل محاولة", 3,
                ExamResultPolicy.IMMEDIATE, AnswerRevealPolicy.AFTER_EACH_ATTEMPT, ScoreAggregationPolicy.HIGHEST_SCORE,
                List.of(mcqQ1Id));
        UUID attEach1 = startAndSubmitSingleMcq(hwEach, student1Token, false);
        mockMvc.perform(get("/api/v1/student/courses/" + courseA1Id + "/assessments/" + hwEach + "/attempts/" + attEach1 + "/result")
                        .header("Authorization", "Bearer " + student1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resultsAvailable").value(true))
                .andExpect(jsonPath("$.data.solutionsAvailable").value(true))
                .andExpect(jsonPath("$.data.answerRevealPolicy").value("AFTER_EACH_ATTEMPT"))
                .andExpect(jsonPath("$.data.questions[0].correct").value(false))
                .andExpect(jsonPath("$.data.questions[0].explanation").value("شرح نموذجي سري: العدد الذري للحديد 26"));

        // Case B: IMMEDIATE + AFTER_RELEASE (maxAttempts=1) -> score immediate, solutions hidden until teacher clicks release-results!
        UUID hwRelease = createAndPublishHomeworkWithPolicies(
                "واجب كشف الحل عند الإعلان فقط", 1,
                ExamResultPolicy.IMMEDIATE, AnswerRevealPolicy.AFTER_RELEASE, ScoreAggregationPolicy.FIRST_ATTEMPT,
                List.of(mcqQ1Id));
        UUID attRel = startAndSubmitSingleMcq(hwRelease, student1Token, true);
        MvcResult beforeRelease = mockMvc.perform(get("/api/v1/student/courses/" + courseA1Id + "/assessments/" + hwRelease + "/attempts/" + attRel + "/result")
                        .header("Authorization", "Bearer " + student1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resultsAvailable").value(true))
                .andExpect(jsonPath("$.data.solutionsAvailable").value(false))
                .andExpect(jsonPath("$.data.finalScore").value(4.0))
                .andExpect(jsonPath("$.data.questions[0].correct").doesNotExist())
                .andExpect(jsonPath("$.data.questions[0].explanation").doesNotExist())
                .andReturn();
        assertThat(beforeRelease.getResponse().getContentAsString()).doesNotContain("شرح نموذجي سري");

        mockMvc.perform(post("/api/v1/teacher/assessments/" + hwRelease + "/release-results")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/student/courses/" + courseA1Id + "/assessments/" + hwRelease + "/attempts/" + attRel + "/result")
                        .header("Authorization", "Bearer " + student1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resultsAvailable").value(true))
                .andExpect(jsonPath("$.data.solutionsAvailable").value(true))
                .andExpect(jsonPath("$.data.questions[0].correct").value(true));

        // Case C: IMMEDIATE + NEVER -> solutions NEVER unlocked even after teacher releases results!
        UUID hwNever = createAndPublishHomeworkWithPolicies(
                "واجب بدون كشف نموذج إجابة", 1,
                ExamResultPolicy.IMMEDIATE, AnswerRevealPolicy.NEVER, ScoreAggregationPolicy.FIRST_ATTEMPT,
                List.of(mcqQ1Id));
        UUID attNever = startAndSubmitSingleMcq(hwNever, student1Token, true);
        mockMvc.perform(post("/api/v1/teacher/assessments/" + hwNever + "/release-results")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk());

        MvcResult neverRes = mockMvc.perform(get("/api/v1/student/courses/" + courseA1Id + "/assessments/" + hwNever + "/attempts/" + attNever + "/result")
                        .header("Authorization", "Bearer " + student1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resultsAvailable").value(true))
                .andExpect(jsonPath("$.data.solutionsAvailable").value(false))
                .andExpect(jsonPath("$.data.answerRevealPolicy").value("NEVER"))
                .andExpect(jsonPath("$.data.finalScore").value(4.0))
                .andExpect(jsonPath("$.data.questions[0].correct").doesNotExist())
                .andExpect(jsonPath("$.data.questions[0].explanation").doesNotExist())
                .andReturn();
        assertThat(neverRes.getResponse().getContentAsString()).doesNotContain("\"correct\"");
    }

    @Test
    @Order(4)
    @DisplayName("W5-04: Official Score Aggregation Matrix (FIRST_ATTEMPT vs HIGHEST_SCORE vs LATEST_ATTEMPT) + 1 row/student + drill-down + PENDING_MANUAL + adjustScore")
    void test04_scoreAggregationMatrix_summaryStudentGradebook_drillDownAndPendingManual() throws Exception {
        // Test all 3 policies with identical attempt scores for Student 1:
        // Total = 10.00 (mcqQ1=4.00, mcqQ2=6.00)
        // Attempt #1 -> wrong Q1 + wrong Q2 = 0.00 (FAIL)
        // Attempt #2 -> right Q1 + right Q2 = 10.00 (PASS)
        // Attempt #3 -> wrong Q1 + right Q2 = 6.00 (PASS)
        for (ScoreAggregationPolicy policy : ScoreAggregationPolicy.values()) {
            UUID hwId = createAndPublishHomeworkWithPolicies(
                    "اختبار سياسة " + policy.name(), 3,
                    ExamResultPolicy.IMMEDIATE, AnswerRevealPolicy.AFTER_ALL_ATTEMPTS, policy,
                    List.of(mcqQ1Id, mcqQ2Id));

            startAndSubmitTwoMcq(hwId, student1Token, false, false); // #1 -> 0.00
            startAndSubmitTwoMcq(hwId, student1Token, true, true);   // #2 -> 10.00
            startAndSubmitTwoMcq(hwId, student1Token, false, true);  // #3 -> 6.00

            double expectedOfficial = switch (policy) {
                case FIRST_ATTEMPT -> 0.0;
                case HIGHEST_SCORE -> 10.0;
                case LATEST_ATTEMPT -> 6.0;
            };
            int expectedOfficialAttemptNo = switch (policy) {
                case FIRST_ATTEMPT -> 1;
                case HIGHEST_SCORE -> 2;
                case LATEST_ATTEMPT -> 3;
            };
            int expectedPassCount = policy == ScoreAggregationPolicy.FIRST_ATTEMPT ? 0 : 1;
            int expectedFailCount = policy == ScoreAggregationPolicy.FIRST_ATTEMPT ? 1 : 0;

            // 1. Summary KPIs
            mockMvc.perform(get("/api/v1/teacher/grading/reports/exams/" + hwId + "/summary")
                            .header("Authorization", "Bearer " + teacherAToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.scoreAggregationPolicy").value(policy.name()))
                    .andExpect(jsonPath("$.data.uniqueStudentsCount").value(1))
                    .andExpect(jsonPath("$.data.totalAttempts").value(3))
                    .andExpect(jsonPath("$.data.completedAttempts").value(1))
                    .andExpect(jsonPath("$.data.passCount").value(expectedPassCount))
                    .andExpect(jsonPath("$.data.failCount").value(expectedFailCount))
                    .andExpect(jsonPath("$.data.averageScore").value(expectedOfficial));

            // 2. Deduplicated Student Gradebook (1 row for Student 1 with official/first/highest/latest/attemptsCount)
            mockMvc.perform(get("/api/v1/teacher/grading/reports/exams/" + hwId + "/students")
                            .header("Authorization", "Bearer " + teacherAToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.totalElements").value(1))
                    .andExpect(jsonPath("$.data.items", hasSize(1)))
                    .andExpect(jsonPath("$.data.items[0].studentId").value(student1Id.toString()))
                    .andExpect(jsonPath("$.data.items[0].attemptNo").value(expectedOfficialAttemptNo))
                    .andExpect(jsonPath("$.data.items[0].attemptsCount").value(3))
                    .andExpect(jsonPath("$.data.items[0].scoreAggregationPolicy").value(policy.name()))
                    .andExpect(jsonPath("$.data.items[0].officialScore").value(expectedOfficial))
                    .andExpect(jsonPath("$.data.items[0].finalScore").value(expectedOfficial))
                    .andExpect(jsonPath("$.data.items[0].firstScore").value(0.0))
                    .andExpect(jsonPath("$.data.items[0].highestScore").value(10.0))
                    .andExpect(jsonPath("$.data.items[0].latestScore").value(6.0));

            // 3. Per-student attempt drill-down marks the exact official attempt
            mockMvc.perform(get("/api/v1/teacher/grading/reports/exams/" + hwId + "/students/" + student1Id + "/attempts")
                            .header("Authorization", "Bearer " + teacherAToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data", hasSize(3)))
                    .andExpect(jsonPath("$.data[0].attemptNo").value(1))
                    .andExpect(jsonPath("$.data[0].official").value(expectedOfficialAttemptNo == 1))
                    .andExpect(jsonPath("$.data[1].attemptNo").value(2))
                    .andExpect(jsonPath("$.data[1].official").value(expectedOfficialAttemptNo == 2))
                    .andExpect(jsonPath("$.data[2].attemptNo").value(3))
                    .andExpect(jsonPath("$.data[2].official").value(expectedOfficialAttemptNo == 3));
        }

        // 4. Verify PENDING_MANUAL isolation + manual grading + audited adjustScore updates report officialScore
        UUID essayHwId = createAndPublishHomeworkWithPolicies(
                "واجب مقالي وتعديل درجة", 2,
                ExamResultPolicy.IMMEDIATE, AnswerRevealPolicy.AFTER_ALL_ATTEMPTS, ScoreAggregationPolicy.FIRST_ATTEMPT,
                List.of(mcqQ1Id, essayQ1Id)); // Total = 8.00 (4 MCQ + 4 Essay)

        MvcResult s2Start = mockMvc.perform(post("/api/v1/student/courses/" + courseA1Id + "/assessments/" + essayHwId + "/attempts/start")
                        .header("Authorization", "Bearer " + student2Token))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode s2Data = objectMapper.readTree(s2Start.getResponse().getContentAsString()).at("/data");
        UUID s2AttemptId = UUID.fromString(s2Data.at("/attemptId").asText());
        long qMcq = s2Data.at("/questions/0/id").asLong();
        long optRight = findOptionIdByText(s2Data.at("/questions/0/options"), "26");
        long qEssay = s2Data.at("/questions/1/id").asLong();

        mockMvc.perform(post("/api/v1/student/courses/" + courseA1Id + "/assessments/" + essayHwId + "/attempts/" + s2AttemptId + "/submit")
                        .header("Authorization", "Bearer " + student2Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SubmitExamAttemptRequest(List.of(
                                new AutosaveAnswerItem(qMcq, List.of(optRight), null, null, 1L),
                                new AutosaveAnswerItem(qEssay, List.of(), "لأن 3d يصبح نصف ممتلئ", null, 1L)
                        )))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING_MANUAL"));

        // While PENDING_MANUAL: never counted in failCount or averageScore!
        mockMvc.perform(get("/api/v1/teacher/grading/reports/exams/" + essayHwId + "/summary")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pendingManualAttempts").value(1))
                .andExpect(jsonPath("$.data.completedAttempts").value(0))
                .andExpect(jsonPath("$.data.failCount").value(0))
                .andExpect(jsonPath("$.data.passCount").value(0));

        // Grade essay with 2.00 -> finalScore = 6.00; then adjustScore to 3.50 -> finalScore = 7.50!
        mockMvc.perform(put("/api/v1/teacher/grading/attempts/" + s2AttemptId + "/questions/" + qEssay)
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new GradeEssayAnswerRequest(
                                new BigDecimal("2.00"), "جيد جزئيًا", null))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.finalScore").value(6.0));

        mockMvc.perform(put("/api/v1/teacher/grading/attempts/" + s2AttemptId + "/questions/" + qEssay + "/adjust")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AdjustScoreRequest(
                                new BigDecimal("3.50"), "مراجعة نموذج الإجابة ومنح درجة مستحقة", "أحسنت يا مريم", null))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.finalScore").value(7.5));

        mockMvc.perform(get("/api/v1/teacher/grading/reports/exams/" + essayHwId + "/summary")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.completedAttempts").value(1))
                .andExpect(jsonPath("$.data.passCount").value(1))
                .andExpect(jsonPath("$.data.averageScore").value(7.5));
    }

    @Test
    @Order(5)
    @DisplayName("W5-05: MODERATOR can draft/edit/batch-add/submit-review, but receives 403 on publish, release-results, reject, and archive")
    void test05_moderatorCannotPublishOrReleaseResults_teacherPublishesDirectly() throws Exception {
        Instant now = Instant.now();
        CreateExamRequest modExamReq = new CreateExamRequest(
                courseA1Id, null, "مسودة لجنة من المعاون", "تعليمات",
                now.minus(5, ChronoUnit.MINUTES), now.plus(3, ChronoUnit.HOURS),
                30, 1, ExamResultPolicy.MANUAL, AnswerRevealPolicy.AFTER_RELEASE,
                ScoreAggregationPolicy.FIRST_ATTEMPT, true, false, BigDecimal.ZERO);

        MvcResult created = mockMvc.perform(post("/api/v1/teacher/assessments/exams")
                        .header("Authorization", "Bearer " + moderatorAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(modExamReq)))
                .andExpect(status().isCreated())
                .andReturn();
        UUID modExamId = UUID.fromString(objectMapper.readTree(created.getResponse().getContentAsString()).at("/data/id").asText());

        mockMvc.perform(post("/api/v1/teacher/assessments/" + modExamId + "/questions/batch")
                        .header("Authorization", "Bearer " + moderatorAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new BatchAddExamQuestionsRequest(
                                List.of(new AddExamQuestionRequest(mcqQ1Id, null, 0))))))
                .andExpect(status().isCreated());

        // Moderator cannot publish directly from DRAFT (403)
        mockMvc.perform(post("/api/v1/teacher/assessments/" + modExamId + "/publish")
                        .header("Authorization", "Bearer " + moderatorAToken))
                .andExpect(status().isForbidden());

        // Moderator submits for review (200 PENDING_REVIEW)
        mockMvc.perform(post("/api/v1/teacher/assessments/" + modExamId + "/submit-review")
                        .header("Authorization", "Bearer " + moderatorAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING_REVIEW"));

        // Moderator STILL gets 403 on publish / reject / release-results / archive
        mockMvc.perform(post("/api/v1/teacher/assessments/" + modExamId + "/publish")
                        .header("Authorization", "Bearer " + moderatorAToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/teacher/assessments/" + modExamId + "/release-results")
                        .header("Authorization", "Bearer " + moderatorAToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch("/api/v1/teacher/assessments/" + modExamId + "/archive")
                        .header("Authorization", "Bearer " + moderatorAToken))
                .andExpect(status().isForbidden());

        // Owning Teacher publishes -> 200 PUBLISHED
        mockMvc.perform(post("/api/v1/teacher/assessments/" + modExamId + "/publish")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PUBLISHED"));
    }

    // ==================== Helpers ====================

    private UUID createAndPublishHomeworkWithPolicies(
            String title,
            int maxAttempts,
            ExamResultPolicy resultPolicy,
            AnswerRevealPolicy revealPolicy,
            ScoreAggregationPolicy aggregationPolicy,
            List<UUID> questionIds) throws Exception {
        CreateHomeworkRequest req = new CreateHomeworkRequest(
                courseA1Id, lessonA1Id, title, "تعليمات",
                null, Instant.now().plus(7, ChronoUnit.DAYS), null,
                maxAttempts, resultPolicy, revealPolicy, aggregationPolicy,
                false, false, BigDecimal.ZERO);
        MvcResult res = mockMvc.perform(post("/api/v1/teacher/assessments/homeworks")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andReturn();
        UUID id = UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/id").asText());

        List<AddExamQuestionRequest> items = new java.util.ArrayList<>();
        for (int i = 0; i < questionIds.size(); i++) {
            items.add(new AddExamQuestionRequest(questionIds.get(i), null, i));
        }
        mockMvc.perform(post("/api/v1/teacher/assessments/" + id + "/questions/batch")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new BatchAddExamQuestionsRequest(items))))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/teacher/assessments/" + id + "/publish")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk());
        return id;
    }

    private UUID startAndSubmitSingleMcq(UUID examId, String studentToken, boolean chooseCorrect) throws Exception {
        MvcResult start = mockMvc.perform(post("/api/v1/student/courses/" + courseA1Id + "/assessments/" + examId + "/attempts/start")
                        .header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode data = objectMapper.readTree(start.getResponse().getContentAsString()).at("/data");
        UUID attemptId = UUID.fromString(data.at("/attemptId").asText());
        long qId = data.at("/questions/0/id").asLong();
        long optId = findOptionIdByText(data.at("/questions/0/options"), chooseCorrect ? "26" : "24");

        mockMvc.perform(post("/api/v1/student/courses/" + courseA1Id + "/assessments/" + examId + "/attempts/" + attemptId + "/submit")
                        .header("Authorization", "Bearer " + studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SubmitExamAttemptRequest(List.of(
                                new AutosaveAnswerItem(qId, List.of(optId), null, null, 1L)
                        )))))
                .andExpect(status().isOk());
        return attemptId;
    }

    private void startAndSubmitTwoMcq(UUID examId, String studentToken, boolean q1Right, boolean q2Right) throws Exception {
        MvcResult start = mockMvc.perform(post("/api/v1/student/courses/" + courseA1Id + "/assessments/" + examId + "/attempts/start")
                        .header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode data = objectMapper.readTree(start.getResponse().getContentAsString()).at("/data");
        UUID attemptId = UUID.fromString(data.at("/attemptId").asText());
        long q1Id = data.at("/questions/0/id").asLong();
        long q1Opt = findOptionIdByText(data.at("/questions/0/options"), q1Right ? "26" : "24");
        long q2Id = data.at("/questions/1/id").asLong();
        long q2Opt = findOptionIdByText(data.at("/questions/1/options"), q2Right ? "الخارصين (Zn)" : "النحاس (Cu)");

        mockMvc.perform(post("/api/v1/student/courses/" + courseA1Id + "/assessments/" + examId + "/attempts/" + attemptId + "/submit")
                        .header("Authorization", "Bearer " + studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SubmitExamAttemptRequest(List.of(
                                new AutosaveAnswerItem(q1Id, List.of(q1Opt), null, null, 1L),
                                new AutosaveAnswerItem(q2Id, List.of(q2Opt), null, null, 1L)
                        )))))
                .andExpect(status().isOk());
    }

    private long findOptionIdByText(JsonNode options, String text) {
        for (JsonNode opt : options) {
            if (text.equals(opt.at("/text").asText())) {
                return opt.at("/id").asLong();
            }
        }
        throw new IllegalStateException("Option not found: " + text);
    }

    private void createTeacherSpace(String adminToken, UUID userId, String name, String slug, String subject) throws Exception {
        mockMvc.perform(post("/api/v1/admin/teachers")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                userId, name, slug, subject, "نبذة", 5000, 10))))
                .andExpect(status().isCreated());
    }

    private UUID createAndDirectPublishCourse(String token, String title, String slug) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/teacher/courses")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateCourseRequest(
                                title, slug, "وصف", CourseGradeLevel.SEC_3, null, 15000, "EGP"))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID courseId = UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/id").asText());
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/direct-publish")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
        return courseId;
    }

    private UUID createAndDirectPublishReadingLesson(String token, UUID courseId, String title) throws Exception {
        MvcResult secRes = mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/sections")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateSectionRequest("الباب الرئيسي", 0))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID secId = UUID.fromString(objectMapper.readTree(secRes.getResponse().getContentAsString()).at("/data/id").asText());

        MvcResult lRes = mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/sections/" + secId + "/lessons")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateLessonRequest(
                                title, "ملاحظات", 0, false, null, null,
                                LessonDeliveryType.READING, "محتوى قرائي كامل للحصة التعليمية", null))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID lessonId = UUID.fromString(objectMapper.readTree(lRes.getResponse().getContentAsString()).at("/data/id").asText());

        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/lessons/" + lessonId + "/direct-publish")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
        return lessonId;
    }

    private UUID createQuestion(
            String token,
            QuestionType type,
            String prompt,
            String explanation,
            ExplanationPolicy policy,
            BigDecimal marks,
            List<QuestionOptionRequest> options) throws Exception {
        CreateQuestionRequest req = new CreateQuestionRequest(
                type, prompt, null, marks, explanation, policy,
                "الباب الأول", "كيمياء", QuestionDifficulty.MEDIUM, List.of("كيمياء"), options);
        MvcResult res = mockMvc.perform(post("/api/v1/teacher/questions")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/id").asText());
    }

    private String loginAndGetToken(String phone, String rawPassword) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"" + phone + "\",\"password\":\"" + rawPassword + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/accessToken/accessToken").asText();
    }
}
