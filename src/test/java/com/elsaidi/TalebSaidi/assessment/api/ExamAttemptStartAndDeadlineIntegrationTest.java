package com.elsaidi.TalebSaidi.assessment.api;

import com.elsaidi.TalebSaidi.assessment.application.ExamAttemptService;
import com.elsaidi.TalebSaidi.assessment.domain.ExamResultPolicy;
import com.elsaidi.TalebSaidi.assessment.domain.ExplanationPolicy;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionDifficulty;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionType;
import com.elsaidi.TalebSaidi.catalog.api.CreateCourseRequest;
import com.elsaidi.TalebSaidi.catalog.api.CreateLessonRequest;
import com.elsaidi.TalebSaidi.catalog.api.CreateSectionRequest;
import com.elsaidi.TalebSaidi.catalog.domain.CourseGradeLevel;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.common.security.PlatformRoles;
import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.enrollment.domain.Enrollment;
import com.elsaidi.TalebSaidi.enrollment.domain.EnrollmentSource;
import com.elsaidi.TalebSaidi.enrollment.infrastructure.EnrollmentRepository;
import com.elsaidi.TalebSaidi.identity.api.UserAccountView;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.GradeLevel;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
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
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@EnabledIf("isPostgres18Available")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@DisplayName("ASM-008 & ASM-009: Idempotent Concurrent Attempt Start & Server-Side UTC Deadline Integration Tests")
class ExamAttemptStartAndDeadlineIntegrationTest {

    private static Postgres18TestServer postgres;

    @Autowired private WebApplicationContext webApplicationContext;
    @Autowired private UserLifecycleService userLifecycleService;
    @Autowired private PasswordHashService passwordHashService;
    @Autowired private RateLimitStore rateLimitStore;
    @Autowired private EnrollmentRepository enrollmentRepository;
    @Autowired private VideoAssetRepository videoAssetRepository;
    @Autowired private ExamAttemptService examAttemptService;
    @Autowired private JdbcTemplate jdbcTemplate;

    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

    private static boolean fixtureReady = false;
    private static UUID teacherId;
    private static String teacherToken;
    private static UUID studentAId;
    private static String studentAToken;
    private static UUID studentBId;
    private static String studentBToken;
    private static String unenrolledStudentToken;
    private static UUID courseId;
    private static UUID lessonId;
    private static UUID question1Id;
    private static UUID question2Id;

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
    static void configureDatasource(DynamicPropertyRegistry registry) {
        if (postgres != null) {
            registry.add("spring.datasource.url", postgres::getJdbcUrl);
            registry.add("spring.datasource.username", postgres::getUsername);
            registry.add("spring.datasource.password", postgres::getPassword);
        }
    }

    @AfterEach
    void restoreUtcClock() {
        examAttemptService.setClock(Clock.systemUTC());
    }

    @BeforeEach
    void setupFixture() throws Exception {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();

        if (!fixtureReady) {
            rateLimitStore.resetLocalCounters();
            String runId = String.format(Locale.ROOT, "%06d", Math.abs(UUID.randomUUID().hashCode() % 900000) + 100000);
            String pass = "Password123!";
            String hash = passwordHashService.hash(pass);

            userLifecycleService.createAccount("010" + runId + "01", "asm8-admin-" + runId + "@test.com", hash, "Super Admin", UserRole.SUPER_ADMIN, true);
            String adminToken = loginAndGetToken("010" + runId + "01", pass);

            UserAccountView teacher = userLifecycleService.createAccount("010" + runId + "02", "asm8-t-" + runId + "@test.com", hash, "أستاذ الفيزياء", UserRole.TEACHER, true);
            teacherId = teacher.id();
            teacherToken = loginAndGetToken("010" + runId + "02", pass);

            UserAccountView studentA = userLifecycleService.createStudentAccount("010" + runId + "03", "asm8-sa-" + runId + "@test.com", hash, "طالب أ", GradeLevel.SEC_3, "أسيوط", "01055551111", true);
            studentAId = studentA.id();
            studentAToken = loginAndGetToken("010" + runId + "03", pass);

            UserAccountView studentB = userLifecycleService.createStudentAccount("010" + runId + "04", "asm8-sb-" + runId + "@test.com", hash, "طالب ب", GradeLevel.SEC_3, "قنا", "01055552222", true);
            studentBId = studentB.id();
            studentBToken = loginAndGetToken("010" + runId + "04", pass);

            userLifecycleService.createStudentAccount("010" + runId + "05", "asm8-su-" + runId + "@test.com", hash, "طالب غير مشترك", GradeLevel.SEC_3, "سوهاج", "01055553333", true);
            unenrolledStudentToken = loginAndGetToken("010" + runId + "05", pass);

            // Create teacher space
            mockMvc.perform(post("/api/v1/admin/teachers")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                    teacherId, "مستر الفيزياء", "physics-asm8-" + runId, "فيزياء", "نبذة", 5000, 10))))
                    .andExpect(status().isCreated());

            // Create & publish course, section, and lesson
            MvcResult cRes = mockMvc.perform(post("/api/v1/teacher/courses")
                            .header("Authorization", "Bearer " + teacherToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateCourseRequest(
                                    "فيزياء 3 ثانوي", "physics-3sec-" + runId, "منهج الفيزياء", CourseGradeLevel.SEC_3, "covers/phy.jpg", 20000, "EGP"))))
                    .andExpect(status().isCreated())
                    .andReturn();
            courseId = UUID.fromString(objectMapper.readTree(cRes.getResponse().getContentAsString()).at("/data/id").asText());

            MvcResult sRes = mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/sections")
                            .header("Authorization", "Bearer " + teacherToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateSectionRequest("الفصل الأول", 0))))
                    .andExpect(status().isCreated())
                    .andReturn();
            UUID secId = UUID.fromString(objectMapper.readTree(sRes.getResponse().getContentAsString()).at("/data/id").asText());

            VideoAsset va = VideoAsset.createPendingUpload(UUID.randomUUID(), teacherId, "mock", "mock-va8-" + runId, "فيديو الدرس", teacherId);
            va.markReady(1200);
            va = videoAssetRepository.saveAndFlush(va);

            MvcResult lRes = mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/sections/" + secId + "/lessons")
                            .header("Authorization", "Bearer " + teacherToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateLessonRequest("التيار الكهربي", "شرح", 0, false, 5, va.getId()))))
                    .andExpect(status().isCreated())
                    .andReturn();
            lessonId = UUID.fromString(objectMapper.readTree(lRes.getResponse().getContentAsString()).at("/data/id").asText());

            mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/lessons/" + lessonId + "/submit").header("Authorization", "Bearer " + teacherToken)).andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/lessons/" + lessonId + "/approve").header("Authorization", "Bearer " + teacherToken)).andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/lessons/" + lessonId + "/publish").header("Authorization", "Bearer " + teacherToken)).andExpect(status().isOk());

            mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/submit").header("Authorization", "Bearer " + teacherToken)).andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/approve").header("Authorization", "Bearer " + teacherToken)).andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/publish").header("Authorization", "Bearer " + teacherToken)).andExpect(status().isOk());

            // Enroll Student A and Student B
            enrollmentRepository.saveAndFlush(Enrollment.createOpenEnded(studentAId, courseId, EnrollmentSource.CODE));
            enrollmentRepository.saveAndFlush(Enrollment.createOpenEnded(studentBId, courseId, EnrollmentSource.CODE));

            // Create 2 bank questions
            question1Id = createBankQuestion("ما هي وحدة قياس شدة التيار؟", "الأمبير", "الفولت", "الأمبير يقيس شدة التيار");
            question2Id = createBankQuestion("ما هي وحدة قياس فرق الجهد؟", "الفولت", "الأوم", "الفولت يقيس فرق الجهد");

            fixtureReady = true;
        }
    }

    @Test
    @Order(1)
    @DisplayName("ASM-008: 12 concurrent start requests with SAME Idempotency-Key create strictly 1 DB row and return identical attempt")
    void test01_ConcurrentStartWithSameIdempotencyKey() throws Exception {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        UUID examId = createAndPublishExam(now.minus(5, ChronoUnit.MINUTES), now.plus(2, ChronoUnit.HOURS), 30, 1, true);

        int threads = 12;
        String sharedIdempotencyKey = "idem-storm-" + UUID.randomUUID();
        AuthenticatedUser callerA = new AuthenticatedUser(studentAId, PlatformRoles.STUDENT, UUID.randomUUID());

        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch fire = new CountDownLatch(1);
        List<Future<StudentExamAttemptView>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                fire.await(5, TimeUnit.SECONDS);
                return examAttemptService.startAttempt(courseId, examId, sharedIdempotencyKey, null, callerA);
            }));
        }

        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        fire.countDown();

        Set<UUID> attemptIds = new HashSet<>();
        Set<Instant> startedAts = new HashSet<>();
        Set<Instant> deadlineAts = new HashSet<>();
        int createdCount = 0;
        int replayCount = 0;

        for (Future<StudentExamAttemptView> f : futures) {
            StudentExamAttemptView view = f.get(15, TimeUnit.SECONDS);
            attemptIds.add(view.attemptId());
            startedAts.add(view.startedAt());
            deadlineAts.add(view.deadlineAt());
            if (view.idempotentReplay()) {
                replayCount++;
            } else {
                createdCount++;
            }
        }
        pool.shutdownNow();

        // Strictly 1 attempt created across all 12 concurrent calls
        assertThat(attemptIds).hasSize(1);
        assertThat(startedAts).hasSize(1);
        assertThat(deadlineAts).hasSize(1);
        assertThat(createdCount).isEqualTo(1);
        assertThat(replayCount).isEqualTo(threads - 1);

        Integer dbRows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM exam_attempts WHERE exam_id = ? AND student_id = ?",
                Integer.class, examId, studentAId);
        assertThat(dbRows).isEqualTo(1);

        // HTTP retry with the same Idempotency-Key returns 200 OK with idempotentReplay=true and ZERO answer keys
        UUID winningAttemptId = attemptIds.iterator().next();
        MvcResult retryRes = mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/start")
                        .header("Authorization", "Bearer " + studentAToken)
                        .header("Idempotency-Key", sharedIdempotencyKey))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(jsonPath("$.data.attemptId").value(winningAttemptId.toString()))
                .andExpect(jsonPath("$.data.idempotentReplay").value(true))
                .andExpect(jsonPath("$.data.attemptNo").value(1))
                .andExpect(jsonPath("$.data.timezone").value("UTC"))
                .andExpect(jsonPath("$.data.graceSeconds").value(5))
                .andExpect(jsonPath("$.data.questions", hasSize(2)))
                .andReturn();

        String rawJson = retryRes.getResponse().getContentAsString();
        assertThat(rawJson).doesNotContain("\"correct\"");
        assertThat(rawJson).doesNotContain("\"isCorrect\"");
        assertThat(rawJson).doesNotContain("\"explanation\"");
    }

    @Test
    @Order(2)
    @DisplayName("ASM-008: 12 concurrent double-click starts WITHOUT Idempotency-Key create strictly 1 DB row")
    void test02_ConcurrentDoubleClickWithoutIdempotencyKey() throws Exception {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        UUID examId = createAndPublishExam(now.minus(5, ChronoUnit.MINUTES), now.plus(2, ChronoUnit.HOURS), 30, 3, false);

        int threads = 12;
        AuthenticatedUser callerA = new AuthenticatedUser(studentAId, PlatformRoles.STUDENT, UUID.randomUUID());

        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch fire = new CountDownLatch(1);
        List<Future<StudentExamAttemptView>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                fire.await(5, TimeUnit.SECONDS);
                return examAttemptService.startAttempt(courseId, examId, null, null, callerA);
            }));
        }

        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        fire.countDown();

        Set<UUID> attemptIds = new HashSet<>();
        int createdCount = 0;
        for (Future<StudentExamAttemptView> f : futures) {
            StudentExamAttemptView view = f.get(15, TimeUnit.SECONDS);
            attemptIds.add(view.attemptId());
            if (!view.idempotentReplay()) {
                createdCount++;
            }
        }
        pool.shutdownNow();

        assertThat(attemptIds).hasSize(1);
        assertThat(createdCount).isEqualTo(1);

        Integer dbRows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM exam_attempts WHERE exam_id = ? AND student_id = ?",
                Integer.class, examId, studentAId);
        assertThat(dbRows).isEqualTo(1);
    }

    @Test
    @Order(3)
    @DisplayName("ASM-008 & BR-08: 10 concurrent starts with DIFFERENT Idempotency-Keys allow strictly 1 IN_PROGRESS attempt and reject 9 with 409 ASM-008")
    void test03_ConcurrentMultiTabWithDistinctKeysEnforcesSingleActiveAttempt() throws Exception {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        UUID homeworkId = createAndPublishHomework(now.plus(2, ChronoUnit.HOURS), 30, 3);

        int threads = 10;
        AuthenticatedUser callerA = new AuthenticatedUser(studentAId, PlatformRoles.STUDENT, UUID.randomUUID());

        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch fire = new CountDownLatch(1);
        AtomicInteger conflictCount = new AtomicInteger(0);
        List<Future<StudentExamAttemptView>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            final String distinctKey = "distinct-tab-key-" + i + "-" + UUID.randomUUID();
            Callable<StudentExamAttemptView> task = () -> {
                ready.countDown();
                fire.await(5, TimeUnit.SECONDS);
                try {
                    return examAttemptService.startAttempt(courseId, homeworkId, distinctKey, null, callerA);
                } catch (BusinessException ex) {
                    if (ex.getErrorCode() == ErrorCode.ATTEMPT_ALREADY_IN_PROGRESS) {
                        conflictCount.incrementAndGet();
                        return null;
                    }
                    throw ex;
                }
            };
            futures.add(pool.submit(task));
        }

        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        fire.countDown();

        List<StudentExamAttemptView> winners = new ArrayList<>();
        for (Future<StudentExamAttemptView> f : futures) {
            StudentExamAttemptView res = f.get(15, TimeUnit.SECONDS);
            if (res != null) {
                winners.add(res);
            }
        }
        pool.shutdownNow();

        assertThat(winners).hasSize(1);
        assertThat(winners.get(0).idempotentReplay()).isFalse();
        assertThat(conflictCount.get()).isEqualTo(threads - 1);

        Integer dbRows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM exam_attempts WHERE exam_id = ? AND student_id = ?",
                Integer.class, homeworkId, studentAId);
        assertThat(dbRows).isEqualTo(1);

        // HTTP verification: sending a new explicit Idempotency-Key while attempt #1 is IN_PROGRESS returns 409 ASM-008
        mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/assessments/" + homeworkId + "/attempts/start")
                        .header("Authorization", "Bearer " + studentAToken)
                        .header("Idempotency-Key", "brand-new-tab-key"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ASM-008"));
    }

    @Test
    @Order(4)
    @DisplayName("ASM-009: Server-side UTC deadline_at = min(started+dur, ends), immune to client clock spoofing, enforces 5s grace boundaries")
    void test04_ServerSideDeadline_ClientSpoofingImmunity_And5sGracePolicy() throws Exception {
        // Window: [now - 1h, now + 1h], duration = 30 minutes
        Instant realNow = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Instant windowStart = realNow.minus(1, ChronoUnit.HOURS);
        Instant windowEnd = realNow.plus(1, ChronoUnit.HOURS);
        UUID examId = createAndPublishExam(windowStart, windowEnd, 30, 1, false);

        // Pin server UTC clock to windowStart + 10 minutes (50m left > 30m duration)
        Instant pinnedStartA = windowStart.plus(10, ChronoUnit.MINUTES);
        examAttemptService.setClock(Clock.fixed(pinnedStartA, ZoneOffset.UTC));

        // 1. Student A sends heavily spoofed client timestamps in BOTH headers and JSON body
        String spoofedJson = """
                {
                  "idempotencyKey": "spoof-test-key-a",
                  "startedAt": "2020-01-01T00:00:00Z",
                  "deadlineAt": "2099-12-31T23:59:59Z",
                  "clientTime": "2020-01-01T00:00:00Z"
                }
                """;
        MvcResult startARes = mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/start")
                        .header("Authorization", "Bearer " + studentAToken)
                        .header("X-Client-Time", "2020-01-01T00:00:00Z")
                        .header("Date", "Wed, 01 Jan 2020 00:00:00 GMT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(spoofedJson))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.startedAt").value(pinnedStartA.toString()))
                .andExpect(jsonPath("$.data.deadlineAt").value(pinnedStartA.plus(30, ChronoUnit.MINUTES).toString()))
                .andExpect(jsonPath("$.data.effectiveDeadlineAt").value(pinnedStartA.plus(30, ChronoUnit.MINUTES).plusSeconds(5).toString()))
                .andExpect(jsonPath("$.data.graceSeconds").value(5))
                .andExpect(jsonPath("$.data.remainingSeconds").value(1800))
                .andExpect(jsonPath("$.data.inGraceWindow").value(false))
                .andExpect(jsonPath("$.data.expired").value(false))
                .andExpect(jsonPath("$.data.timezone").value("UTC"))
                .andReturn();

        UUID attemptAId = UUID.fromString(objectMapper.readTree(startARes.getResponse().getContentAsString()).at("/data/attemptId").asText());

        // Verify persisted PostgreSQL timestamps match server UTC clock (completely ignoring client spoofing)
        Timestamp dbStarted = jdbcTemplate.queryForObject("SELECT started_at FROM exam_attempts WHERE id = ?", Timestamp.class, attemptAId);
        Timestamp dbDeadline = jdbcTemplate.queryForObject("SELECT deadline_at FROM exam_attempts WHERE id = ?", Timestamp.class, attemptAId);
        assertThat(dbStarted.toInstant()).isEqualTo(pinnedStartA);
        assertThat(dbDeadline.toInstant()).isEqualTo(pinnedStartA.plus(30, ChronoUnit.MINUTES));

        // 2. Late entry test (Student B starts 10 minutes before windowEnd; duration is 30m -> deadline MUST be capped at windowEnd!)
        Instant lateStartB = windowEnd.minus(10, ChronoUnit.MINUTES);
        examAttemptService.setClock(Clock.fixed(lateStartB, ZoneOffset.UTC));

        MvcResult startBRes = mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/start")
                        .header("Authorization", "Bearer " + studentBToken)
                        .header("Idempotency-Key", "late-start-b")
                        .header("X-Client-Time", "2020-01-01T00:00:00Z"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.startedAt").value(lateStartB.toString()))
                .andExpect(jsonPath("$.data.deadlineAt").value(windowEnd.toString()))
                .andExpect(jsonPath("$.data.effectiveDeadlineAt").value(windowEnd.plusSeconds(5).toString()))
                .andExpect(jsonPath("$.data.remainingSeconds").value(600))
                .andReturn();

        UUID attemptBId = UUID.fromString(objectMapper.readTree(startBRes.getResponse().getContentAsString()).at("/data/attemptId").asText());

        // 3. Test exact 5-second grace boundaries via GET /attempts/{attemptId}
        // 3a. Exact deadline (windowEnd): remaining=0, inGrace=false, expired=false
        examAttemptService.setClock(Clock.fixed(windowEnd, ZoneOffset.UTC));
        mockMvc.perform(get("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/" + attemptBId)
                        .header("Authorization", "Bearer " + studentBToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.remainingSeconds").value(0))
                .andExpect(jsonPath("$.data.inGraceWindow").value(false))
                .andExpect(jsonPath("$.data.expired").value(false));

        // 3b. Inside grace window (+3s): remaining=0, inGrace=true, expired=false
        examAttemptService.setClock(Clock.fixed(windowEnd.plusSeconds(3), ZoneOffset.UTC));
        mockMvc.perform(get("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/" + attemptBId)
                        .header("Authorization", "Bearer " + studentBToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.remainingSeconds").value(0))
                .andExpect(jsonPath("$.data.inGraceWindow").value(true))
                .andExpect(jsonPath("$.data.expired").value(false));

        // 3c. Exact grace boundary (+5s inclusive): remaining=0, inGrace=true, expired=false
        examAttemptService.setClock(Clock.fixed(windowEnd.plusSeconds(5), ZoneOffset.UTC));
        mockMvc.perform(get("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/" + attemptBId)
                        .header("Authorization", "Bearer " + studentBToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.remainingSeconds").value(0))
                .andExpect(jsonPath("$.data.inGraceWindow").value(true))
                .andExpect(jsonPath("$.data.expired").value(false));

        // 3d. Past grace window (+6s): remaining=0, inGrace=false, expired=true
        examAttemptService.setClock(Clock.fixed(windowEnd.plusSeconds(6), ZoneOffset.UTC));
        mockMvc.perform(get("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/" + attemptBId)
                        .header("Authorization", "Bearer " + studentBToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.remainingSeconds").value(0))
                .andExpect(jsonPath("$.data.inGraceWindow").value(false))
                .andExpect(jsonPath("$.data.expired").value(true));
    }

    @Test
    @Order(5)
    @DisplayName("ASM-008 & ASM-009: Max attempts limit, completed idempotency replay, window closed, unenrolled & cross-student IDOR protection")
    void test05_MaxAttempts_WindowGuard_AndSecurityIsolation() throws Exception {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        UUID homeworkId = createAndPublishHomework(now.plus(3, ChronoUnit.HOURS), 20, 2);

        // 1. Unenrolled student blocked (403 BIZ-004)
        mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/assessments/" + homeworkId + "/attempts/start")
                        .header("Authorization", "Bearer " + unenrolledStudentToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("BIZ-004"));

        // 2. Teacher blocked from student attempt endpoint (403)
        mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/assessments/" + homeworkId + "/attempts/start")
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isForbidden());

        // 3. Conflicting header vs body Idempotency-Key rejected (400)
        mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/assessments/" + homeworkId + "/attempts/start")
                        .header("Authorization", "Bearer " + studentAToken)
                        .header("Idempotency-Key", "header-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idempotencyKey\":\"body-key\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("GEN-002"));

        // 4. Student A starts Attempt #1 with key-1
        MvcResult a1Res = mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/assessments/" + homeworkId + "/attempts/start")
                        .header("Authorization", "Bearer " + studentAToken)
                        .header("Idempotency-Key", "hw-key-1"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.attemptNo").value(1))
                .andReturn();
        UUID attempt1Id = UUID.fromString(objectMapper.readTree(a1Res.getResponse().getContentAsString()).at("/data/attemptId").asText());

        // 5. Cross-student IDOR protection: Student B cannot fetch Student A's attempt (404 ASM-010)
        mockMvc.perform(get("/api/v1/student/courses/" + courseId + "/assessments/" + homeworkId + "/attempts/" + attempt1Id)
                        .header("Authorization", "Bearer " + studentBToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ASM-010"));

        // 6. Finalize Attempt #1 in DB -> replaying key-1 still returns Attempt #1 (idempotency preserved after submission)
        jdbcTemplate.update(
                "UPDATE exam_attempts SET status = 'GRADED', submit_reason = 'STUDENT', submitted_at = now(), final_score = 10.00 WHERE id = ?",
                attempt1Id);

        mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/assessments/" + homeworkId + "/attempts/start")
                        .header("Authorization", "Bearer " + studentAToken)
                        .header("Idempotency-Key", "hw-key-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.attemptId").value(attempt1Id.toString()))
                .andExpect(jsonPath("$.data.idempotentReplay").value(true))
                .andExpect(jsonPath("$.data.status").value("GRADED"));

        // 7. Start Attempt #2 with key-2 -> succeeds (201 Created, attemptNo = 2)
        MvcResult a2Res = mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/assessments/" + homeworkId + "/attempts/start")
                        .header("Authorization", "Bearer " + studentAToken)
                        .header("Idempotency-Key", "hw-key-2"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.attemptNo").value(2))
                .andReturn();
        UUID attempt2Id = UUID.fromString(objectMapper.readTree(a2Res.getResponse().getContentAsString()).at("/data/attemptId").asText());

        // Finalize Attempt #2 -> Attempt #3 must fail with 403 ASM-009 MAX_ATTEMPTS_EXCEEDED
        jdbcTemplate.update(
                "UPDATE exam_attempts SET status = 'GRADED', submit_reason = 'STUDENT', submitted_at = now(), final_score = 10.00 WHERE id = ?",
                attempt2Id);

        mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/assessments/" + homeworkId + "/attempts/start")
                        .header("Authorization", "Bearer " + studentAToken)
                        .header("Idempotency-Key", "hw-key-3"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ASM-009"));

        // 8. List student's own attempts returns both attempts ordered by attemptNo DESC
        mockMvc.perform(get("/api/v1/student/courses/" + courseId + "/assessments/" + homeworkId + "/attempts")
                        .header("Authorization", "Bearer " + studentAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(2)))
                .andExpect(jsonPath("$.data[0].attemptNo").value(2))
                .andExpect(jsonPath("$.data[1].attemptNo").value(1));

        // 9. Upcoming exam window blocked (403 ASM-007)
        UUID upcomingExamId = createAndPublishExam(now.plus(2, ChronoUnit.HOURS), now.plus(4, ChronoUnit.HOURS), 30, 1, false);
        mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/assessments/" + upcomingExamId + "/attempts/start")
                        .header("Authorization", "Bearer " + studentAToken)
                        .header("Idempotency-Key", "upcoming-start-key"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ASM-007"));

        // 10. Audit log contains EXAM_ATTEMPT_STARTED entries
        Integer auditCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE action = 'EXAM_ATTEMPT_STARTED' AND entity_id = ?",
                Integer.class, attempt1Id.toString());
        assertThat(auditCount).isGreaterThanOrEqualTo(1);
    }

    // ==================== Helpers ====================

    private UUID createBankQuestion(String text, String correctOpt, String wrongOpt, String explanation) throws Exception {
        CreateQuestionRequest req = new CreateQuestionRequest(
                QuestionType.MCQ_SINGLE, text, null, new BigDecimal("5.00"), explanation,
                ExplanationPolicy.AFTER_SUBMISSION, "الكهرباء", "فيزياء", QuestionDifficulty.MEDIUM, List.of("كهرباء"),
                List.of(
                        new QuestionOptionRequest(correctOpt, true, 0),
                        new QuestionOptionRequest(wrongOpt, false, 1)
                ));
        MvcResult res = mockMvc.perform(post("/api/v1/teacher/questions")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/id").asText());
    }

    private UUID createAndPublishExam(Instant startsAt, Instant endsAt, int durationMin, int maxAttempts, boolean shuffle) throws Exception {
        CreateExamRequest req = new CreateExamRequest(
                courseId, null, "امتحان فيزياء " + UUID.randomUUID().toString().substring(0, 6),
                "أجب بدقة", startsAt, endsAt, durationMin, maxAttempts, ExamResultPolicy.IMMEDIATE, shuffle, BigDecimal.ZERO);
        MvcResult cRes = mockMvc.perform(post("/api/v1/teacher/assessments/exams")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andReturn();
        UUID examId = UUID.fromString(objectMapper.readTree(cRes.getResponse().getContentAsString()).at("/data/id").asText());
        attachQuestionsAndPublish(examId);
        return examId;
    }

    private UUID createAndPublishHomework(Instant dueAt, Integer durationMin, int maxAttempts) throws Exception {
        CreateHomeworkRequest req = new CreateHomeworkRequest(
                courseId, lessonId, "واجب فيزياء " + UUID.randomUUID().toString().substring(0, 6),
                "حل الواجب", null, dueAt, durationMin, maxAttempts, ExamResultPolicy.IMMEDIATE, false, BigDecimal.ZERO);
        MvcResult cRes = mockMvc.perform(post("/api/v1/teacher/assessments/homeworks")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andReturn();
        UUID hwId = UUID.fromString(objectMapper.readTree(cRes.getResponse().getContentAsString()).at("/data/id").asText());
        attachQuestionsAndPublish(hwId);
        return hwId;
    }

    private void attachQuestionsAndPublish(UUID assessmentId) throws Exception {
        BatchAddExamQuestionsRequest batch = new BatchAddExamQuestionsRequest(List.of(
                new AddExamQuestionRequest(question1Id, new BigDecimal("5.00"), 0),
                new AddExamQuestionRequest(question2Id, new BigDecimal("5.00"), 1)
        ));
        mockMvc.perform(post("/api/v1/teacher/assessments/" + assessmentId + "/questions/batch")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(batch)))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/teacher/assessments/" + assessmentId + "/publish")
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isOk());
    }

    private String loginAndGetToken(String phone, String password) throws Exception {
        String body = String.format("{\"phone\":\"%s\",\"password\":\"%s\"}", phone, password);
        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode root = objectMapper.readTree(res.getResponse().getContentAsString());
        return root.at("/data/accessToken/accessToken").asText();
    }
}
