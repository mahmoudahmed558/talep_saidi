package com.elsaidi.TalebSaidi.quality;

import com.elsaidi.TalebSaidi.assessment.api.AddExamQuestionRequest;
import com.elsaidi.TalebSaidi.assessment.api.AutosaveAnswerItem;
import com.elsaidi.TalebSaidi.assessment.api.BatchAddExamQuestionsRequest;
import com.elsaidi.TalebSaidi.assessment.api.CreateExamRequest;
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
import com.elsaidi.TalebSaidi.common.security.PermissionBundle;
import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.common.security.StaffPermission;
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
import com.elsaidi.TalebSaidi.media.domain.VideoAsset;
import com.elsaidi.TalebSaidi.media.infrastructure.persistence.VideoAssetRepository;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Repair Wave 01 comprehensive security and data integrity verification suite (PROMPT 01):
 * <ul>
 *   <li><strong>ISS-10A:</strong> Anti-answer-leak separation ({@code resultsAvailable} vs {@code solutionsAvailable}),
 *       strict {@code maxAttempts}, {@code MANUAL} policy, and concurrent start/submit idempotency.</li>
 *   <li><strong>ISS-09A:</strong> {@code /api/v1/teacher/scope} wire contract, live moderator permission grant/revoke,
 *       and strict {@code 403} rejection for {@code MODERATOR} on approve/publish/archive/release-results/adjustScore.</li>
 *   <li><strong>ISS-07B:</strong> Migration {@code V017} {@code ck_staff_permissions_valid} DB constraint, conflict-safe
 *       legacy backfill, phone normalization in {@code inviteStaffMember}, {@code correlationId} on {@code ApiError},
 *       and {@code 200 OK} on {@code GET /api/v1/teacher/team}.</li>
 *   <li><strong>ISS-10B:</strong> Per-student deduplication in {@code getExamReportSummary} and
 *       {@code findStudentExamScoresReport} across multi-attempt and {@code PENDING_MANUAL} submissions.</li>
 * </ul>
 */
@SpringBootTest
@EnabledIf("com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer#isAvailable")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class Wave01SecurityAndIntegrityIntegrationTest {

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
    @Autowired private VideoAssetRepository videoAssetRepository;
    @Autowired private RateLimitStore rateLimitStore;
    @Autowired private JdbcTemplate jdbcTemplate;

    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

    private static boolean fixtureReady = false;
    private static String password = "Wave01#SecurePassword";
    private static UUID teacherAId;
    private static String teacherAToken;
    private static UUID moderatorAId;
    private static String moderatorAToken;
    private static UUID courseAId;
    private static UUID sectionAId;
    private static UUID lessonAId;
    private static UUID student1Id;
    private static String student1Token;
    private static UUID student2Id;
    private static String student2Token;
    private static UUID mcqQ1Id;
    private static UUID essayQ1Id;

    @BeforeEach
    void setUp() throws Exception {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        rateLimitStore.resetLocalCounters();

        if (!fixtureReady) {
            String runId = String.format(Locale.ROOT, "%06d", Math.abs(UUID.randomUUID().hashCode() % 800000) + 100000);
            String hash = passwordHashService.hash(password);

            userLifecycleService.createAccount("010" + runId + "01", "w1-admin-" + runId + "@saidi.eg", hash, "مدير النظام", UserRole.SUPER_ADMIN, true);
            String adminToken = loginAndGetToken("010" + runId + "01", password);

            UserAccountView teacherA = userLifecycleService.createAccount("010" + runId + "02", "w1-ta-" + runId + "@saidi.eg", hash, "أ. علاء الفيزياء", UserRole.TEACHER, true);
            teacherAId = teacherA.id();
            teacherAToken = loginAndGetToken("010" + runId + "02", password);

            mockMvc.perform(post("/api/v1/admin/teachers")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                    teacherAId, "أ. علاء الفيزياء", "wave1-phy-" + runId, "فيزياء", "نبذة", 5000, 10))))
                    .andExpect(status().isCreated());

            // Invite Moderator via unnormalized local phone format to prove ISS-07B phone normalization + FULL bundle
            MvcResult inviteRes = mockMvc.perform(post("/api/v1/teacher/staff/invite")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new InviteStaffRequest(
                                    "أحمد السوهاجي",
                                    "011" + runId + "03",
                                    "w1-mod-" + runId + "@saidi.eg",
                                    password,
                                    PermissionBundle.FULL,
                                    Set.of()))))
                    .andExpect(status().isCreated())
                    .andReturn();
            moderatorAId = UUID.fromString(objectMapper.readTree(inviteRes.getResponse().getContentAsString()).at("/data/staffUserId").asText());
            moderatorAToken = loginAndGetToken("011" + runId + "03", password);

            // Create & publish Course + Section + Lesson
            MvcResult cRes = mockMvc.perform(post("/api/v1/teacher/courses")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateCourseRequest(
                                    "فيزياء 3ث — الموجة الأولى", "w1-course-" + runId, "وصف", CourseGradeLevel.SEC_3, null, 20000, "EGP"))))
                    .andExpect(status().isCreated())
                    .andReturn();
            courseAId = UUID.fromString(objectMapper.readTree(cRes.getResponse().getContentAsString()).at("/data/id").asText());

            MvcResult sRes = mockMvc.perform(post("/api/v1/teacher/courses/" + courseAId + "/sections")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateSectionRequest("الباب الأول", 0))))
                    .andExpect(status().isCreated())
                    .andReturn();
            sectionAId = UUID.fromString(objectMapper.readTree(sRes.getResponse().getContentAsString()).at("/data/id").asText());

            VideoAsset va = VideoAsset.createPendingUpload(UUID.randomUUID(), teacherAId, "mock", "w1-vid-" + runId, "فيديو", teacherAId);
            va.markReady(1200);
            va = videoAssetRepository.saveAndFlush(va);

            MvcResult lRes = mockMvc.perform(post("/api/v1/teacher/courses/" + courseAId + "/sections/" + sectionAId + "/lessons")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateLessonRequest("الحصة الأولى", "مقدمة", 0, false, 5, va.getId()))))
                    .andExpect(status().isCreated())
                    .andReturn();
            lessonAId = UUID.fromString(objectMapper.readTree(lRes.getResponse().getContentAsString()).at("/data/id").asText());

            mockMvc.perform(post("/api/v1/teacher/courses/" + courseAId + "/lessons/" + lessonAId + "/submit").header("Authorization", "Bearer " + teacherAToken)).andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/teacher/courses/" + courseAId + "/lessons/" + lessonAId + "/approve").header("Authorization", "Bearer " + teacherAToken)).andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/teacher/courses/" + courseAId + "/lessons/" + lessonAId + "/publish").header("Authorization", "Bearer " + teacherAToken)).andExpect(status().isOk());

            mockMvc.perform(post("/api/v1/teacher/courses/" + courseAId + "/submit").header("Authorization", "Bearer " + teacherAToken)).andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/teacher/courses/" + courseAId + "/approve").header("Authorization", "Bearer " + teacherAToken)).andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/teacher/courses/" + courseAId + "/publish").header("Authorization", "Bearer " + teacherAToken)).andExpect(status().isOk());

            // Students
            UserAccountView s1 = userLifecycleService.createAccount("012" + runId + "11", "w1-s1-" + runId + "@saidi.eg", hash, "يوسف المنياوي", UserRole.STUDENT, true);
            student1Id = s1.id();
            student1Token = loginAndGetToken("012" + runId + "11", password);
            enrollmentRepository.saveAndFlush(Enrollment.createOpenEnded(student1Id, courseAId, EnrollmentSource.CODE));

            UserAccountView s2 = userLifecycleService.createAccount("012" + runId + "12", "w1-s2-" + runId + "@saidi.eg", hash, "سارة الأقصرية", UserRole.STUDENT, true);
            student2Id = s2.id();
            student2Token = loginAndGetToken("012" + runId + "12", password);
            enrollmentRepository.saveAndFlush(Enrollment.createOpenEnded(student2Id, courseAId, EnrollmentSource.CODE));

            // Questions
            mcqQ1Id = createQuestion(teacherAToken, QuestionType.MCQ_SINGLE,
                    "تُقاس المقاومة الكهربية بوحدة:",
                    "شرح سري: الأوم يكافئ فولت لكل أمبير",
                    ExplanationPolicy.AFTER_SUBMISSION,
                    new BigDecimal("5.00"),
                    List.of(
                            new QuestionOptionRequest("الأوم (Ohm)", true, 0),
                            new QuestionOptionRequest("الفولت (Volt)", false, 1)
                    ));

            essayQ1Id = createQuestion(teacherAToken, QuestionType.ESSAY,
                    "علل: يفضل استخدام أسلاك النحاس في التوصيل الكهربي.",
                    "لصغر مقاومته النوعية وكبر توصيليته الكهربية.",
                    ExplanationPolicy.AFTER_RESULTS_RELEASE,
                    new BigDecimal("5.00"),
                    List.of());

            fixtureReady = true;
        }
    }

    @Test
    @Order(1)
    @DisplayName("ISS-10A (1): maxAttempts=1 rejects 2nd attempt (403 ASM-009) and prevents concurrent start race")
    void test01_maxAttemptsOne_rejectsSecondAttemptAndConcurrentStartRaces() throws Exception {
        Instant now = Instant.now();
        UUID examId = createAndPublishExam(
                "امتحان رسمي محاولة واحدة",
                1,
                ExamResultPolicy.IMMEDIATE,
                now.minus(5, ChronoUnit.MINUTES),
                now.plus(2, ChronoUnit.HOURS),
                30,
                List.of(new AddExamQuestionRequest(mcqQ1Id, new BigDecimal("5.00"), 0))
        );

        // Concurrent start race: 6 threads trying to start simultaneously without sharing an idempotency key
        int threads = 6;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit((Callable<Integer>) () -> {
                ready.countDown();
                go.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(post("/api/v1/student/courses/" + courseAId + "/assessments/" + examId + "/attempts/start")
                                .header("Authorization", "Bearer " + student1Token))
                        .andReturn()
                        .getResponse()
                        .getStatus();
            }));
        }
        ready.await(5, TimeUnit.SECONDS);
        go.countDown();
        for (Future<Integer> f : futures) {
            assertThat(f.get(10, TimeUnit.SECONDS)).isIn(200, 201, 409);
        }
        pool.shutdownNow();

        Integer activeCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM exam_attempts WHERE exam_id = ? AND student_id = ?",
                Integer.class, examId, student1Id);
        assertThat(activeCount).isEqualTo(1);

        UUID attempt1Id = jdbcTemplate.queryForObject(
                "SELECT id FROM exam_attempts WHERE exam_id = ? AND student_id = ?",
                UUID.class, examId, student1Id);

        // Submit Attempt #1
        mockMvc.perform(post("/api/v1/student/courses/" + courseAId + "/assessments/" + examId + "/attempts/" + attempt1Id + "/submit")
                        .header("Authorization", "Bearer " + student1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("GRADED"));

        // Attempt #2 MUST be rejected server-side with 403 MAX_ATTEMPTS_EXCEEDED + correlationId present on ApiError
        mockMvc.perform(post("/api/v1/student/courses/" + courseAId + "/assessments/" + examId + "/attempts/start")
                        .header("Authorization", "Bearer " + student1Token)
                        .header("Idempotency-Key", "wave1-second-attempt-blocked"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ASM-009"))
                .andExpect(jsonPath("$.correlationId").isNotEmpty());
    }

    @Test
    @Order(2)
    @DisplayName("ISS-10A (2): Multi-attempt (maxAttempts=2) omits ALL answer keys/explanations on wire after Attempt #1, then unlocks after Attempt #2")
    void test02_twoAllowedAttempts_hidesAnswerKeyAfterFirstAttempt_andUnlocksAfterSecondAttempt() throws Exception {
        UUID hwId = createAndPublishHomework(
                "تكليف تدريبي بمحاورتين",
                2,
                ExamResultPolicy.IMMEDIATE,
                Instant.now().plus(7, ChronoUnit.DAYS),
                List.of(new AddExamQuestionRequest(mcqQ1Id, new BigDecimal("5.00"), 0))
        );

        // Start Attempt #1
        MvcResult start1 = mockMvc.perform(post("/api/v1/student/courses/" + courseAId + "/assessments/" + hwId + "/attempts/start")
                        .header("Authorization", "Bearer " + student1Token)
                        .header("Idempotency-Key", "w1-hw-att-1"))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode start1Data = objectMapper.readTree(start1.getResponse().getContentAsString()).at("/data");
        UUID attempt1Id = UUID.fromString(start1Data.at("/attemptId").asText());
        long examQId = start1Data.at("/questions/0/id").asLong();
        long correctOptId = start1Data.at("/questions/0/options/0/id").asLong();
        long wrongOptId = start1Data.at("/questions/0/options/1/id").asLong();

        // Submit Attempt #1 with WRONG option
        SubmitExamAttemptRequest sub1 = new SubmitExamAttemptRequest(List.of(
                new AutosaveAnswerItem(examQId, List.of(wrongOptId), null, null, 1L)
        ));
        mockMvc.perform(post("/api/v1/student/courses/" + courseAId + "/assessments/" + hwId + "/attempts/" + attempt1Id + "/submit")
                        .header("Authorization", "Bearer " + student1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(sub1)))
                .andExpect(status().isOk());

        // Fetch Result after Attempt #1: Score IS available, Solutions MUST BE STRICTLY ABSENT FROM RAW WIRE JSON!
        MvcResult res1 = mockMvc.perform(get("/api/v1/student/courses/" + courseAId + "/assessments/" + hwId + "/attempts/" + attempt1Id + "/result")
                        .header("Authorization", "Bearer " + student1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resultsAvailable").value(true))
                .andExpect(jsonPath("$.data.solutionsAvailable").value(false))
                .andExpect(jsonPath("$.data.finalScore").value(0.0))
                .andExpect(jsonPath("$.data.questions", hasSize(1)))
                .andExpect(jsonPath("$.data.questions[0].awardedScore").doesNotExist())
                .andExpect(jsonPath("$.data.questions[0].correct").doesNotExist())
                .andExpect(jsonPath("$.data.questions[0].explanation").doesNotExist())
                .andExpect(jsonPath("$.data.questions[0].options[0].correct").doesNotExist())
                .andExpect(jsonPath("$.data.questions[0].options[1].correct").doesNotExist())
                .andReturn();

        String rawWireJson = res1.getResponse().getContentAsString();
        assertThat(rawWireJson).doesNotContain("\"correct\"");
        assertThat(rawWireJson).doesNotContain("شرح سري");

        // Start & Submit Attempt #2 with CORRECT option
        MvcResult start2 = mockMvc.perform(post("/api/v1/student/courses/" + courseAId + "/assessments/" + hwId + "/attempts/start")
                        .header("Authorization", "Bearer " + student1Token)
                        .header("Idempotency-Key", "w1-hw-att-2"))
                .andExpect(status().isCreated())
                .andReturn();
        UUID attempt2Id = UUID.fromString(objectMapper.readTree(start2.getResponse().getContentAsString()).at("/data/attemptId").asText());

        SubmitExamAttemptRequest sub2 = new SubmitExamAttemptRequest(List.of(
                new AutosaveAnswerItem(examQId, List.of(correctOptId), null, null, 1L)
        ));
        mockMvc.perform(post("/api/v1/student/courses/" + courseAId + "/assessments/" + hwId + "/attempts/" + attempt2Id + "/submit")
                        .header("Authorization", "Bearer " + student1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(sub2)))
                .andExpect(status().isOk());

        // Now finalizedAttemptsCount (2) >= maxAttempts (2) -> solutions & explanations UNLOCK!
        mockMvc.perform(get("/api/v1/student/courses/" + courseAId + "/assessments/" + hwId + "/attempts/" + attempt2Id + "/result")
                        .header("Authorization", "Bearer " + student1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resultsAvailable").value(true))
                .andExpect(jsonPath("$.data.solutionsAvailable").value(true))
                .andExpect(jsonPath("$.data.finalScore").value(5.0))
                .andExpect(jsonPath("$.data.questions[0].correct").value(true))
                .andExpect(jsonPath("$.data.questions[0].awardedScore").value(5.0))
                .andExpect(jsonPath("$.data.questions[0].explanation").value("شرح سري: الأوم يكافئ فولت لكل أمبير"))
                .andExpect(jsonPath("$.data.questions[0].options[0].correct").value(true))
                .andExpect(jsonPath("$.data.questions[0].options[1].correct").value(false));

        // Attempt history preserved in DB (both Attempt #1 and Attempt #2 exist)
        Integer historyCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM exam_attempts WHERE exam_id = ? AND student_id = ?",
                Integer.class, hwId, student1Id);
        assertThat(historyCount).isEqualTo(2);
    }

    @Test
    @Order(3)
    @DisplayName("ISS-10A (3): MANUAL policy never reveals solutions automatically; concurrent duplicate submit never double-grades")
    void test03_manualPolicyNeverRevealsSolutionsAutomatically_andConcurrentDuplicateSubmitIsIdempotent() throws Exception {
        Instant now = Instant.now();
        UUID manualExamId = createAndPublishExam(
                "امتحان يدوي الإعلان",
                1,
                ExamResultPolicy.MANUAL,
                now.minus(5, ChronoUnit.MINUTES),
                now.plus(2, ChronoUnit.HOURS),
                30,
                List.of(new AddExamQuestionRequest(mcqQ1Id, new BigDecimal("5.00"), 0))
        );

        MvcResult startRes = mockMvc.perform(post("/api/v1/student/courses/" + courseAId + "/assessments/" + manualExamId + "/attempts/start")
                        .header("Authorization", "Bearer " + student1Token))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode startData = objectMapper.readTree(startRes.getResponse().getContentAsString()).at("/data");
        UUID attemptId = UUID.fromString(startData.at("/attemptId").asText());
        long examQId = startData.at("/questions/0/id").asLong();
        long correctOptId = startData.at("/questions/0/options/0/id").asLong();

        String submitBody = objectMapper.writeValueAsString(new SubmitExamAttemptRequest(List.of(
                new AutosaveAnswerItem(examQId, List.of(correctOptId), null, null, 1L)
        )));

        // Concurrent duplicate submissions (5 parallel threads)
        int threads = 5;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Integer>> submitFutures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            submitFutures.add(pool.submit(() -> {
                ready.countDown();
                go.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(post("/api/v1/student/courses/" + courseAId + "/assessments/" + manualExamId + "/attempts/" + attemptId + "/submit")
                                .header("Authorization", "Bearer " + student1Token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(submitBody))
                        .andReturn()
                        .getResponse()
                        .getStatus();
            }));
        }
        ready.await(5, TimeUnit.SECONDS);
        go.countDown();
        for (Future<Integer> f : submitFutures) {
            assertThat(f.get(10, TimeUnit.SECONDS)).isEqualTo(200);
        }
        pool.shutdownNow();

        Integer answerRowCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM attempt_answers WHERE attempt_id = ?", Integer.class, attemptId);
        assertThat(answerRowCount).isEqualTo(1);
        BigDecimal dbScore = jdbcTemplate.queryForObject(
                "SELECT final_score FROM exam_attempts WHERE id = ?", BigDecimal.class, attemptId);
        assertThat(dbScore).isEqualByComparingTo("5.00");

        // Before teacher releases results: strictly hidden
        mockMvc.perform(get("/api/v1/student/courses/" + courseAId + "/assessments/" + manualExamId + "/attempts/" + attemptId + "/result")
                        .header("Authorization", "Bearer " + student1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resultsAvailable").value(false))
                .andExpect(jsonPath("$.data.solutionsAvailable").value(false))
                .andExpect(jsonPath("$.data.finalScore").doesNotExist())
                .andExpect(jsonPath("$.data.questions", hasSize(0)));

        // Moderator CANNOT release results (403)
        mockMvc.perform(post("/api/v1/teacher/assessments/" + manualExamId + "/release-results")
                        .header("Authorization", "Bearer " + moderatorAToken))
                .andExpect(status().isForbidden());

        // Owning Teacher releases results -> unlocked
        mockMvc.perform(post("/api/v1/teacher/assessments/" + manualExamId + "/release-results")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/student/courses/" + courseAId + "/assessments/" + manualExamId + "/attempts/" + attemptId + "/result")
                        .header("Authorization", "Bearer " + student1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resultsAvailable").value(true))
                .andExpect(jsonPath("$.data.solutionsAvailable").value(true))
                .andExpect(jsonPath("$.data.finalScore").value(5.0));
    }

    @Test
    @Order(4)
    @DisplayName("ISS-09A: /teacher/scope wire contract, live permission grant/revoke, and strict 403 for MODERATOR on owner-only actions & adjustScore")
    void test04_moderatorScopeContract_livePermissionToggle_andStrictOwnerOnlyActionsBlocked() throws Exception {
        // 1. Exact wire JSON contract of GET /api/v1/teacher/scope
        mockMvc.perform(get("/api/v1/teacher/scope")
                        .header("Authorization", "Bearer " + moderatorAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.effectiveTeacherId").value(teacherAId.toString()))
                .andExpect(jsonPath("$.data.actorUserId").value(moderatorAId.toString()))
                .andExpect(jsonPath("$.data.actorRole").value("MODERATOR"))
                .andExpect(jsonPath("$.data.owner").value(false))
                .andExpect(jsonPath("$.data.effectivePermissions", hasSize(7)));

        // 2. Live revoke QUESTION_WRITE -> immediate 403 on POST /api/v1/teacher/questions
        mockMvc.perform(post("/api/v1/teacher/staff/" + moderatorAId + "/permissions/revoke")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"permissions\":[\"QUESTION_WRITE\"]}"))
                .andExpect(status().isOk());

        CreateQuestionRequest qReq = new CreateQuestionRequest(
                QuestionType.TRUE_FALSE, "سؤال تجربة صلاحية المعاون؟", null, new BigDecimal("2.00"),
                null, ExplanationPolicy.AFTER_SUBMISSION, "الباب الأول", "فيزياء", QuestionDifficulty.EASY,
                List.of("فيزياء"), List.of(new QuestionOptionRequest("صح", true, 0), new QuestionOptionRequest("خطأ", false, 1)));

        mockMvc.perform(post("/api/v1/teacher/questions")
                        .header("Authorization", "Bearer " + moderatorAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(qReq)))
                .andExpect(status().isForbidden());

        // Re-grant QUESTION_WRITE -> immediate 201 Created
        mockMvc.perform(post("/api/v1/teacher/staff/" + moderatorAId + "/permissions/grant")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"permissions\":[\"QUESTION_WRITE\"]}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/teacher/questions")
                        .header("Authorization", "Bearer " + moderatorAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(qReq)))
                .andExpect(status().isCreated());

        // 3. Moderator creates a draft Course & submits for review (allowed), then attempts approve/publish/archive directly (MUST BE 403!)
        MvcResult modCourseRes = mockMvc.perform(post("/api/v1/teacher/courses")
                        .header("Authorization", "Bearer " + moderatorAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateCourseRequest(
                                "مسودة المعاون", "mod-draft-" + UUID.randomUUID().toString().substring(0, 8),
                                "مسودة", CourseGradeLevel.SEC_3, null, 15000, "EGP"))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID modDraftCourseId = UUID.fromString(objectMapper.readTree(modCourseRes.getResponse().getContentAsString()).at("/data/id").asText());

        mockMvc.perform(post("/api/v1/teacher/courses/" + modDraftCourseId + "/submit")
                        .header("Authorization", "Bearer " + moderatorAToken))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/teacher/courses/" + modDraftCourseId + "/approve")
                        .header("Authorization", "Bearer " + moderatorAToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/teacher/courses/" + modDraftCourseId + "/publish")
                        .header("Authorization", "Bearer " + moderatorAToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch("/api/v1/teacher/courses/" + modDraftCourseId + "/archive")
                        .header("Authorization", "Bearer " + moderatorAToken))
                .andExpect(status().isForbidden());

        // 4. Moderator creates a draft Homework & submits for review, then attempts publish/reject/archive directly (MUST BE 403!)
        MvcResult modHwRes = mockMvc.perform(post("/api/v1/teacher/assessments/homeworks")
                        .header("Authorization", "Bearer " + moderatorAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateHomeworkRequest(
                                courseAId, lessonAId, "تكليف المعاون", "تعليمات", null, null, null, 1,
                                ExamResultPolicy.IMMEDIATE, false, BigDecimal.ZERO))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID modHwId = UUID.fromString(objectMapper.readTree(modHwRes.getResponse().getContentAsString()).at("/data/id").asText());

        mockMvc.perform(post("/api/v1/teacher/assessments/" + modHwId + "/questions/batch")
                        .header("Authorization", "Bearer " + moderatorAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new BatchAddExamQuestionsRequest(
                                List.of(new AddExamQuestionRequest(essayQ1Id, new BigDecimal("5.00"), 0))))))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/teacher/assessments/" + modHwId + "/submit-review")
                        .header("Authorization", "Bearer " + moderatorAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"جاهز لمراجعة الأستاذ\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/teacher/assessments/" + modHwId + "/publish")
                        .header("Authorization", "Bearer " + moderatorAToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/teacher/assessments/" + modHwId + "/reject")
                        .header("Authorization", "Bearer " + moderatorAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reviewNote\":\"محاولة رفض غير مصرح بها\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch("/api/v1/teacher/assessments/" + modHwId + "/archive")
                        .header("Authorization", "Bearer " + moderatorAToken))
                .andExpect(status().isForbidden());

        // 5. Owning Teacher publishes modHwId; Student submits essay; Moderator grades initial essay (200 OK),
        //    then Moderator tries adjustScore on the graded attempt -> MUST BE REJECTED 403!
        mockMvc.perform(post("/api/v1/teacher/assessments/" + modHwId + "/publish")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk());

        MvcResult stStart = mockMvc.perform(post("/api/v1/student/courses/" + courseAId + "/assessments/" + modHwId + "/attempts/start")
                        .header("Authorization", "Bearer " + student1Token))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode stData = objectMapper.readTree(stStart.getResponse().getContentAsString()).at("/data");
        UUID essayAttemptId = UUID.fromString(stData.at("/attemptId").asText());
        long examEssayQId = stData.at("/questions/0/id").asLong();

        mockMvc.perform(post("/api/v1/student/courses/" + courseAId + "/assessments/" + modHwId + "/attempts/" + essayAttemptId + "/submit")
                        .header("Authorization", "Bearer " + student1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SubmitExamAttemptRequest(List.of(
                                new AutosaveAnswerItem(examEssayQId, List.of(), "لأن النحاس توصيليته عالية", null, 1L)
                        )))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING_MANUAL"));

        // Moderator CAN perform initial essay grading (ESSAY_GRADE permission)
        mockMvc.perform(put("/api/v1/teacher/grading/attempts/" + essayAttemptId + "/questions/" + examEssayQId)
                        .header("Authorization", "Bearer " + moderatorAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new GradeEssayAnswerRequest(
                                new BigDecimal("4.00"), "أحسنت يا يوسف", null))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.attemptStatus").value("GRADED"));

        // Moderator CANNOT adjust an already-graded score (strictly owning TEACHER only -> 403 Forbidden)
        mockMvc.perform(put("/api/v1/teacher/grading/attempts/" + essayAttemptId + "/questions/" + examEssayQId + "/adjust")
                        .header("Authorization", "Bearer " + moderatorAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AdjustScoreRequest(
                                new BigDecimal("5.00"), "محاولة تعديل درجة معتمدة من المعاون", null, null))))
                .andExpect(status().isForbidden());
    }

    @Test
    @Order(5)
    @DisplayName("ISS-07B: V017 ck_staff_permissions_valid rejects legacy keys, phone is normalized on invite, and GET /teacher/team returns 200 OK")
    void test05_staffPermissionsMigrationConstraint_phoneNormalization_andTeamEndpointNo500() throws Exception {
        UUID staffId = jdbcTemplate.queryForObject(
                "SELECT id FROM teacher_staff WHERE teacher_id = ? AND staff_user_id = ?",
                UUID.class, teacherAId, moderatorAId);
        assertThat(staffId).isNotNull();

        // DB CHECK constraint ck_staff_permissions_valid strictly blocks legacy/corrupt permission keys
        for (String legacyInvalidKey : List.of("QUESTION_BANK_WRITE", "EXAM_CREATE", "ENROLLMENT_VIEW", "PUBLISH_ALL")) {
            assertThatThrownBy(() -> jdbcTemplate.update(
                    "INSERT INTO staff_permissions (staff_id, permission) VALUES (?, ?)",
                    staffId, legacyInvalidKey))
                    .isInstanceOf(DataIntegrityViolationException.class);
        }

        // Verify invited moderator's phone was normalized to canonical E.164 (+20...) in users table
        String storedPhone = jdbcTemplate.queryForObject(
                "SELECT phone FROM users WHERE id = ?", String.class, moderatorAId);
        assertThat(storedPhone).startsWith("+2011");

        // GET /api/v1/teacher/team returns 200 OK with masked phone and all 7 canonical permissions
        mockMvc.perform(get("/api/v1/teacher/team")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].staffUserId").value(moderatorAId.toString()))
                .andExpect(jsonPath("$.data[0].permissions", hasSize(7)));
    }

    @Test
    @Order(6)
    @DisplayName("ISS-10B: Exam report summary & student scores deduplicate multi-attempt students and keep PENDING_MANUAL separate from failCount")
    void test06_examReportsDeduplicateMultiAttemptStudents_andKeepPendingManualSeparateFromFail() throws Exception {
        UUID reportHwId = createAndPublishHomework(
                "تكليف اختبار دقة الإحصاءات",
                3,
                ExamResultPolicy.IMMEDIATE,
                Instant.now().plus(7, ChronoUnit.DAYS),
                List.of(
                        new AddExamQuestionRequest(mcqQ1Id, new BigDecimal("5.00"), 0),
                        new AddExamQuestionRequest(essayQ1Id, new BigDecimal("5.00"), 1)
                ) // Total = 10.00
        );

        // Student 1 takes 3 attempts:
        // Attempt #1 -> 0.00 MCQ + 2.00 Essay = 2.00 (Fail)
        submitAndGradeMixedAttempt(reportHwId, student1Token, false, new BigDecimal("2.00"));
        // Attempt #2 -> 0.00 MCQ + 4.00 Essay = 4.00 (Fail)
        submitAndGradeMixedAttempt(reportHwId, student1Token, false, new BigDecimal("4.00"));
        // Attempt #3 -> 5.00 MCQ + 4.00 Essay = 9.00 (Pass!)
        submitAndGradeMixedAttempt(reportHwId, student1Token, true, new BigDecimal("4.00"));

        // Student 2 takes 1 attempt and leaves Essay PENDING_MANUAL (NOT graded yet)
        MvcResult s2Start = mockMvc.perform(post("/api/v1/student/courses/" + courseAId + "/assessments/" + reportHwId + "/attempts/start")
                        .header("Authorization", "Bearer " + student2Token))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode s2Data = objectMapper.readTree(s2Start.getResponse().getContentAsString()).at("/data");
        UUID s2AttemptId = UUID.fromString(s2Data.at("/attemptId").asText());
        long qMcqId = s2Data.at("/questions/0/id").asLong();
        long optRight = s2Data.at("/questions/0/options/0/id").asLong();
        long qEssayId = s2Data.at("/questions/1/id").asLong();

        mockMvc.perform(post("/api/v1/student/courses/" + courseAId + "/assessments/" + reportHwId + "/attempts/" + s2AttemptId + "/submit")
                        .header("Authorization", "Bearer " + student2Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SubmitExamAttemptRequest(List.of(
                                new AutosaveAnswerItem(qMcqId, List.of(optRight), null, null, 1L),
                                new AutosaveAnswerItem(qEssayId, List.of(), "إجابة سارة بانتظار التصحيح", null, 1L)
                        )))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING_MANUAL"));

        // Verify Summary KPIs: totalAttempts=4, completedAttempts=1 (S1 once!), pendingManualAttempts=1 (S2),
        // passCount=1, failCount=0, averageScore=9.00!
        mockMvc.perform(get("/api/v1/teacher/grading/reports/exams/" + reportHwId + "/summary")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalAttempts").value(4))
                .andExpect(jsonPath("$.data.completedAttempts").value(1))
                .andExpect(jsonPath("$.data.pendingManualAttempts").value(1))
                .andExpect(jsonPath("$.data.passCount").value(1))
                .andExpect(jsonPath("$.data.failCount").value(0))
                .andExpect(jsonPath("$.data.averageScore").value(9.00));

        // Verify Student Scores Table: strictly 2 distinct student rows (S1 with attemptNo=3 & 9.00, S2 with PENDING_MANUAL)
        mockMvc.perform(get("/api/v1/teacher/grading/reports/exams/" + reportHwId + "/students")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(2))
                .andExpect(jsonPath("$.data.items", hasSize(2)))
                .andExpect(jsonPath("$.data.items[0].studentId").value(student1Id.toString()))
                .andExpect(jsonPath("$.data.items[0].attemptNo").value(3))
                .andExpect(jsonPath("$.data.items[0].finalScore").value(9.00))
                .andExpect(jsonPath("$.data.items[1].studentId").value(student2Id.toString()))
                .andExpect(jsonPath("$.data.items[1].status").value("PENDING_MANUAL"));
    }

    // ==================== Helpers ====================

    private void submitAndGradeMixedAttempt(UUID examId, String studentToken, boolean chooseRightMcq, BigDecimal essayScore) throws Exception {
        MvcResult start = mockMvc.perform(post("/api/v1/student/courses/" + courseAId + "/assessments/" + examId + "/attempts/start")
                        .header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode data = objectMapper.readTree(start.getResponse().getContentAsString()).at("/data");
        UUID attemptId = UUID.fromString(data.at("/attemptId").asText());
        long qMcqId = data.at("/questions/0/id").asLong();
        long chosenOpt = data.at("/questions/0/options/" + (chooseRightMcq ? "0" : "1") + "/id").asLong();
        long qEssayId = data.at("/questions/1/id").asLong();

        mockMvc.perform(post("/api/v1/student/courses/" + courseAId + "/assessments/" + examId + "/attempts/" + attemptId + "/submit")
                        .header("Authorization", "Bearer " + studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SubmitExamAttemptRequest(List.of(
                                new AutosaveAnswerItem(qMcqId, List.of(chosenOpt), null, null, 1L),
                                new AutosaveAnswerItem(qEssayId, List.of(), "إجابة مقالية تجريبية", null, 1L)
                        )))))
                .andExpect(status().isOk());

        mockMvc.perform(put("/api/v1/teacher/grading/attempts/" + attemptId + "/questions/" + qEssayId)
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new GradeEssayAnswerRequest(essayScore, "تم التصحيح", null))))
                .andExpect(status().isOk());
    }

    private String loginAndGetToken(String phone, String rawPassword) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"" + phone + "\",\"password\":\"" + rawPassword + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/accessToken/accessToken").asText();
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
                "الباب الأول", "فيزياء", QuestionDifficulty.MEDIUM, List.of("فيزياء"), options);
        MvcResult res = mockMvc.perform(post("/api/v1/teacher/questions")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/id").asText());
    }

    private UUID createAndPublishExam(
            String title,
            int maxAttempts,
            ExamResultPolicy policy,
            Instant startsAt,
            Instant endsAt,
            int durationMin,
            List<AddExamQuestionRequest> questions) throws Exception {
        CreateExamRequest req = new CreateExamRequest(
                courseAId, null, title, "تعليمات اللجنة", startsAt, endsAt, durationMin, maxAttempts, policy, false, BigDecimal.ZERO);
        MvcResult res = mockMvc.perform(post("/api/v1/teacher/assessments/exams")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andReturn();
        UUID id = UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/id").asText());

        mockMvc.perform(post("/api/v1/teacher/assessments/" + id + "/questions/batch")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new BatchAddExamQuestionsRequest(questions))))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/teacher/assessments/" + id + "/publish")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk());
        return id;
    }

    private UUID createAndPublishHomework(
            String title,
            int maxAttempts,
            ExamResultPolicy policy,
            Instant dueAt,
            List<AddExamQuestionRequest> questions) throws Exception {
        CreateHomeworkRequest req = new CreateHomeworkRequest(
                courseAId, lessonAId, title, "حل التكليف", null, dueAt, null, maxAttempts, policy, false, BigDecimal.ZERO);
        MvcResult res = mockMvc.perform(post("/api/v1/teacher/assessments/homeworks")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andReturn();
        UUID id = UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/id").asText());

        mockMvc.perform(post("/api/v1/teacher/assessments/" + id + "/questions/batch")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new BatchAddExamQuestionsRequest(questions))))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/teacher/assessments/" + id + "/publish")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk());
        return id;
    }
}
