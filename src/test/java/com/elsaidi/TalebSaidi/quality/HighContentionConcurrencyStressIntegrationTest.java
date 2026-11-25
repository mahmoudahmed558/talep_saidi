package com.elsaidi.TalebSaidi.quality;

import com.elsaidi.TalebSaidi.assessment.api.AddExamQuestionRequest;
import com.elsaidi.TalebSaidi.assessment.api.AutosaveAnswerItem;
import com.elsaidi.TalebSaidi.assessment.api.AutosaveAnswersRequest;
import com.elsaidi.TalebSaidi.assessment.api.BatchAddExamQuestionsRequest;
import com.elsaidi.TalebSaidi.assessment.api.CreateExamRequest;
import com.elsaidi.TalebSaidi.assessment.api.CreateQuestionRequest;
import com.elsaidi.TalebSaidi.assessment.api.QuestionOptionRequest;
import com.elsaidi.TalebSaidi.assessment.api.StudentExamAttemptView;
import com.elsaidi.TalebSaidi.assessment.application.ExamAttemptService;
import com.elsaidi.TalebSaidi.assessment.application.ExamAttemptSubmissionService;
import com.elsaidi.TalebSaidi.assessment.domain.ExamResultPolicy;
import com.elsaidi.TalebSaidi.assessment.domain.ExplanationPolicy;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionDifficulty;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionType;
import com.elsaidi.TalebSaidi.catalog.api.CreateCourseRequest;
import com.elsaidi.TalebSaidi.catalog.domain.CourseGradeLevel;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.common.security.PlatformRoles;
import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.enrollment.api.RedeemActivationCodeRequest;
import com.elsaidi.TalebSaidi.enrollment.domain.Enrollment;
import com.elsaidi.TalebSaidi.enrollment.domain.EnrollmentSource;
import com.elsaidi.TalebSaidi.enrollment.infrastructure.EnrollmentRepository;
import com.elsaidi.TalebSaidi.grading.api.GradeEssayAnswerRequest;
import com.elsaidi.TalebSaidi.identity.api.LoginRequest;
import com.elsaidi.TalebSaidi.identity.api.UserAccountView;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.GradeLevel;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.teacherspace.api.AddStaffRequest;
import com.elsaidi.TalebSaidi.teacherspace.api.CreateTeacherSpaceRequest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * High-Contention Concurrency & Network Outage Replay Stress Suite (QA-005, QA-006, QA-007).
 *
 * <ul>
 *   <li><strong>QA-005:</strong> 25 parallel HTTP activation-code redemptions -> exactly 1 winner, 24 BIZ-002 rejects, 0 5xx, latency p50/p95 logged.</li>
 *   <li><strong>QA-006:</strong> 30 parallel exam attempt starts -> 1 DB row; simultaneous two-grader essay scoring (Teacher + Moderator) -> serialized via {@code FOR UPDATE} with exact {@code final_score}.</li>
 *   <li><strong>QA-007:</strong> Offline queue multi-question batch replay after 40s network blackout (within 60s D-014 grace) -> preserves latest {@code clientSeq} answers without losing draft or exceeding deadline.</li>
 * </ul>
 */
@SpringBootTest
@TestPropertySource(properties = "app.assessment.auto-submit-enabled=false")
@EnabledIf("isPostgres18Available")
@DisplayName("QA-005, QA-006 & QA-007: High-Contention Activation Code, Exam Attempt/Grading & Offline Replay Stress Suite")
class HighContentionConcurrencyStressIntegrationTest {

    private static final Logger log = LoggerFactory.getLogger(HighContentionConcurrencyStressIntegrationTest.class);
    private static Postgres18TestServer postgres;

    @Autowired private WebApplicationContext webApplicationContext;
    @Autowired private UserLifecycleService userLifecycleService;
    @Autowired private PasswordHashService passwordHashService;
    @Autowired private RateLimitStore rateLimitStore;
    @Autowired private EnrollmentRepository enrollmentRepository;
    @Autowired private ExamAttemptService examAttemptService;
    @Autowired private ExamAttemptSubmissionService submissionService;
    @Autowired private JdbcTemplate jdbcTemplate;

    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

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
    static void configureDatasource(DynamicPropertyRegistry registry) {
        if (postgres != null) {
            registry.add("spring.datasource.url", postgres::getJdbcUrl);
            registry.add("spring.datasource.username", postgres::getUsername);
            registry.add("spring.datasource.password", postgres::getPassword);
        }
    }

    @AfterEach
    void restoreClocks() {
        examAttemptService.setClock(Clock.systemUTC());
        submissionService.setClock(Clock.systemUTC());
    }

    @BeforeEach
    void setUp() {
        rateLimitStore.resetLocalCounters();
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    @Test
    @DisplayName("QA-005: 25 parallel HTTP activation-code redemption requests -> EXACTLY 1 enrollment created, 24 BIZ-002 conflicts, 0 5xx errors")
    void qa005_twentyFiveParallelHttpRedemptions_exactlyOneSuccessWithLatencyTelemetry() throws Exception {
        String run = String.format(Locale.ROOT, "%05d", Math.abs(UUID.randomUUID().hashCode() % 80000) + 10000);
        String pass = "Stress#2026";
        String hash = passwordHashService.hash(pass);

        userLifecycleService.createAccount("0108" + run + "01", "qa5-adm-" + run + "@test.com", hash, "Admin", UserRole.SUPER_ADMIN, true);
        String adminToken = login("0108" + run + "01", pass);

        UserAccountView teacher = userLifecycleService.createAccount("0108" + run + "02", "qa5-t-" + run + "@test.com", hash, "أ. طارق", UserRole.TEACHER, true);
        String teacherToken = login("0108" + run + "02", pass);

        mockMvc.perform(post("/api/v1/admin/teachers")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                teacher.id(), "أ. طارق أحياء", "qa5-bio-" + run, "أحياء", "نبذة", 5000, 5))))
                .andExpect(status().isCreated());

        UUID courseId = createAndPublishCourse(teacherToken, "أحياء 3ث", "bio-" + run);
        MvcResult batchRes = mockMvc.perform(post("/api/v1/teacher/activation-batches")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":\"" + courseId + "\",\"quantity\":1}"))
                .andExpect(status().isCreated()).andReturn();
        String contestedCode = objectMapper.readTree(batchRes.getResponse().getContentAsString()).at("/data/codes/0").asText();

        int contenders = 25;
        List<String> studentTokens = new ArrayList<>();
        for (int i = 0; i < contenders; i++) {
            String suffix = String.format(Locale.ROOT, "%02d", 10 + i);
            userLifecycleService.createStudentAccount("0118" + run + suffix, null, hash, "متنافس " + i, GradeLevel.SEC_3, "المنيا", null, true);
            rateLimitStore.resetLocalCounters();
            studentTokens.add(login("0118" + run + suffix, pass));
        }
        rateLimitStore.resetLocalCounters();

        ExecutorService pool = Executors.newFixedThreadPool(contenders);
        CountDownLatch ready = new CountDownLatch(contenders);
        CountDownLatch go = new CountDownLatch(1);
        AtomicInteger wins = new AtomicInteger(0);
        AtomicInteger conflicts = new AtomicInteger(0);
        AtomicInteger serverErrors = new AtomicInteger(0);
        List<Long> latenciesMs = Collections.synchronizedList(new ArrayList<>());

        String jsonPayload = objectMapper.writeValueAsString(new RedeemActivationCodeRequest(contestedCode));
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < contenders; i++) {
            final String token = studentTokens.get(i);
            final String ip = "10.25.0." + (i + 1);
            futures.add(pool.submit(() -> {
                ready.countDown();
                go.await(10, TimeUnit.SECONDS);
                long t0 = System.nanoTime();
                MvcResult res = mockMvc.perform(post("/api/v1/student/activation-codes/redeem")
                                .header("Authorization", "Bearer " + token)
                                .with(req -> {
                                    req.setRemoteAddr(ip);
                                    return req;
                                })
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(jsonPayload))
                        .andReturn();
                latenciesMs.add(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - t0));
                int sc = res.getResponse().getStatus();
                if (sc == 201 || sc == 200) {
                    wins.incrementAndGet();
                } else if (sc == 409) {
                    conflicts.incrementAndGet();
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

        Collections.sort(latenciesMs);
        long p50 = latenciesMs.get(latenciesMs.size() / 2);
        long p95 = latenciesMs.get((int) Math.min(latenciesMs.size() - 1, Math.ceil(latenciesMs.size() * 0.95) - 1));
        long max = latenciesMs.getLast();
        log.info("QA-005 25-thread code redemption telemetry: wins={}, conflicts={}, 5xx={}, p50={}ms, p95={}ms, max={}ms",
                wins.get(), conflicts.get(), serverErrors.get(), p50, p95, max);

        assertThat(serverErrors.get()).isZero();
        assertThat(wins.get()).isEqualTo(1);
        assertThat(conflicts.get()).isEqualTo(contenders - 1);

        Integer dbEnrollments = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM enrollments WHERE course_id = ?", Integer.class, courseId);
        assertThat(dbEnrollments).isEqualTo(1);
    }

    @Test
    @DisplayName("QA-006: 30 parallel startAttempt calls create 1 row, and simultaneous Teacher + Moderator essay grading serializes via FOR UPDATE to exact final_score")
    void qa006_thirtyParallelStartsAndSimultaneousTwoGraderEssayLock_deterministicFinalState() throws Exception {
        String run = String.format(Locale.ROOT, "%05d", Math.abs(UUID.randomUUID().hashCode() % 80000) + 10000);
        String pass = "Stress#2026";
        String hash = passwordHashService.hash(pass);

        userLifecycleService.createAccount("0128" + run + "01", "qa6-adm-" + run + "@test.com", hash, "Admin", UserRole.SUPER_ADMIN, true);
        String adminToken = login("0128" + run + "01", pass);

        UserAccountView teacher = userLifecycleService.createAccount("0128" + run + "02", "qa6-t-" + run + "@test.com", hash, "أ. خالد", UserRole.TEACHER, true);
        String teacherToken = login("0128" + run + "02", pass);

        UserAccountView moderator = userLifecycleService.createAccount("0128" + run + "03", "qa6-m-" + run + "@test.com", hash, "معاون تصحيح", UserRole.MODERATOR, true);
        String moderatorToken = login("0128" + run + "03", pass);

        UserAccountView student = userLifecycleService.createStudentAccount("0158" + run + "04", null, hash, "طالب امتحان", GradeLevel.SEC_3, "سوهاج", null, true);
        String studentToken = login("0158" + run + "04", pass);

        mockMvc.perform(post("/api/v1/admin/teachers")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                teacher.id(), "أ. خالد جيولوجيا", "qa6-geo-" + run, "جيولوجيا", "نبذة", 5000, 5))))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/teacher/staff")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AddStaffRequest(moderator.id()))))
                .andExpect(status().isCreated());
        mockMvc.perform(put("/api/v1/teacher/staff/" + moderator.id() + "/permissions/bundle/FULL")
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isOk());

        UUID courseId = createAndPublishCourse(teacherToken, "جيولوجيا 3ث", "geo-" + run);
        enrollmentRepository.saveAndFlush(Enrollment.createOpenEnded(student.id(), courseId, EnrollmentSource.CODE));

        UUID qMcq = createQuestion(teacherToken, QuestionType.MCQ_SINGLE, "مقياس موهس يقيس؟",
                List.of(new QuestionOptionRequest("الصلادة", true, 0), new QuestionOptionRequest("الكثافة", false, 1)));
        UUID qEssay1 = createQuestion(teacherToken, QuestionType.ESSAY, "عرف الفالق العادي.", List.of());
        UUID qEssay2 = createQuestion(teacherToken, QuestionType.ESSAY, "عرف الفالق المعكوس.", List.of());

        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        UUID examId = createAndPublishExam(teacherToken, courseId, now.minus(5, ChronoUnit.MINUTES), now.plus(60, ChronoUnit.MINUTES), 30, List.of(qMcq, qEssay1, qEssay2));

        // Part A: 30 parallel startAttempt calls for the SAME student & exam
        int startThreads = 30;
        AuthenticatedUser caller = new AuthenticatedUser(student.id(), PlatformRoles.STUDENT, UUID.randomUUID());
        ExecutorService startPool = Executors.newFixedThreadPool(startThreads);
        CountDownLatch startReady = new CountDownLatch(startThreads);
        CountDownLatch startGo = new CountDownLatch(1);
        List<Future<UUID>> startFutures = new ArrayList<>();

        for (int i = 0; i < startThreads; i++) {
            startFutures.add(startPool.submit(() -> {
                startReady.countDown();
                startGo.await(10, TimeUnit.SECONDS);
                StudentExamAttemptView v = examAttemptService.startAttempt(courseId, examId, "same-click-key", null, caller);
                return v.attemptId();
            }));
        }
        assertThat(startReady.await(10, TimeUnit.SECONDS)).isTrue();
        startGo.countDown();

        Set<UUID> distinctAttemptIds = new HashSet<>();
        for (Future<UUID> f : startFutures) {
            distinctAttemptIds.add(f.get(15, TimeUnit.SECONDS));
        }
        startPool.shutdownNow();

        assertThat(distinctAttemptIds).hasSize(1);
        UUID attemptId = distinctAttemptIds.iterator().next();
        Integer attemptRowCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM exam_attempts WHERE exam_id = ? AND student_id = ?",
                Integer.class, examId, student.id());
        assertThat(attemptRowCount).isEqualTo(1);

        // Answer MCQ (5.00) + both essays and submit -> PENDING_MANUAL
        StudentExamAttemptView detail = examAttemptService.getAttempt(courseId, examId, attemptId, caller);
        Long eqMcq = detail.questions().get(0).id();
        Long optCorrect = detail.questions().get(0).options().get(0).id();
        Long eqEssay1 = detail.questions().get(1).id();
        Long eqEssay2 = detail.questions().get(2).id();

        submissionService.autosaveAnswers(courseId, examId, attemptId, new AutosaveAnswersRequest(List.of(
                new AutosaveAnswerItem(eqMcq, List.of(optCorrect), null, null, 1L),
                new AutosaveAnswerItem(eqEssay1, List.of(), "كسر يصاحبه إزاحة لأسفل", null, 1L),
                new AutosaveAnswerItem(eqEssay2, List.of(), "كسر يصاحبه إزاحة لأعلى", null, 1L)
        )), caller);
        submissionService.submitAttempt(courseId, examId, attemptId, null, caller);

        // Part B: Simultaneous Two-Grader Race (Teacher grades Essay 1 = 4.00 while Moderator grades Essay 2 = 3.50)
        ExecutorService gradePool = Executors.newFixedThreadPool(2);
        CountDownLatch gradeReady = new CountDownLatch(2);
        CountDownLatch gradeGo = new CountDownLatch(1);

        Future<Integer> g1 = gradePool.submit(() -> {
            gradeReady.countDown();
            gradeGo.await(5, TimeUnit.SECONDS);
            return mockMvc.perform(put("/api/v1/teacher/grading/attempts/" + attemptId + "/questions/" + eqEssay1)
                            .header("Authorization", "Bearer " + teacherToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new GradeEssayAnswerRequest(new BigDecimal("4.00"), "إجابة دقيقة", null))))
                    .andReturn().getResponse().getStatus();
        });
        Future<Integer> g2 = gradePool.submit(() -> {
            gradeReady.countDown();
            gradeGo.await(5, TimeUnit.SECONDS);
            return mockMvc.perform(put("/api/v1/teacher/grading/attempts/" + attemptId + "/questions/" + eqEssay2)
                            .header("Authorization", "Bearer " + moderatorToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new GradeEssayAnswerRequest(new BigDecimal("3.50"), "جيد جداً", null))))
                    .andReturn().getResponse().getStatus();
        });

        assertThat(gradeReady.await(5, TimeUnit.SECONDS)).isTrue();
        gradeGo.countDown();
        assertThat(g1.get(15, TimeUnit.SECONDS)).isEqualTo(200);
        assertThat(g2.get(15, TimeUnit.SECONDS)).isEqualTo(200);
        gradePool.shutdownNow();

        // FOR UPDATE row lock ensures the attempt transitions cleanly to GRADED with exact 5.00 + 4.00 + 3.50 = 12.50!
        String finalStatus = jdbcTemplate.queryForObject("SELECT status FROM exam_attempts WHERE id = ?", String.class, attemptId);
        BigDecimal finalScore = jdbcTemplate.queryForObject("SELECT final_score FROM exam_attempts WHERE id = ?", BigDecimal.class, attemptId);
        assertThat(finalStatus).isEqualTo("GRADED");
        assertThat(finalScore).isEqualByComparingTo("12.50");
    }

    @Test
    @DisplayName("QA-007: Offline queue multi-question batch replay after 40s network blackout (within 60s D-014 grace) preserves latest answers")
    void qa007_offlineQueueBatchReplayWithinReconnectGrace_preservesLatestSequenceWithoutExceedingDeadline() throws Exception {
        String run = String.format(Locale.ROOT, "%05d", Math.abs(UUID.randomUUID().hashCode() % 80000) + 10000);
        String pass = "Stress#2026";
        String hash = passwordHashService.hash(pass);

        userLifecycleService.createAccount("0107" + run + "01", "qa7-adm-" + run + "@test.com", hash, "Admin", UserRole.SUPER_ADMIN, true);
        String adminToken = login("0107" + run + "01", pass);

        UserAccountView teacher = userLifecycleService.createAccount("0107" + run + "02", "qa7-t-" + run + "@test.com", hash, "أ. سمير", UserRole.TEACHER, true);
        String teacherToken = login("0107" + run + "02", pass);

        UserAccountView student = userLifecycleService.createStudentAccount("0117" + run + "03", null, hash, "طالب شبكة ضعيفة", GradeLevel.SEC_3, "أسوان", null, true);
        String studentToken = login("0117" + run + "03", pass);

        mockMvc.perform(post("/api/v1/admin/teachers")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                teacher.id(), "أ. سمير تاريخ", "qa7-hist-" + run, "تاريخ", "نبذة", 5000, 5))))
                .andExpect(status().isCreated());

        UUID courseId = createAndPublishCourse(teacherToken, "تاريخ 3ث", "hist-" + run);
        enrollmentRepository.saveAndFlush(Enrollment.createOpenEnded(student.id(), courseId, EnrollmentSource.CODE));

        UUID q1 = createQuestion(teacherToken, QuestionType.MCQ_SINGLE, "تاريخ الحملة الفرنسية؟",
                List.of(new QuestionOptionRequest("1798", true, 0), new QuestionOptionRequest("1805", false, 1)));
        UUID q2 = createQuestion(teacherToken, QuestionType.MCQ_SINGLE, "تولي محمد علي الحكم؟",
                List.of(new QuestionOptionRequest("1805", true, 0), new QuestionOptionRequest("1882", false, 1)));

        Instant t0 = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        UUID examId = createAndPublishExam(teacherToken, courseId, t0.minus(5, ChronoUnit.MINUTES), t0.plus(60, ChronoUnit.MINUTES), 30, List.of(q1, q2));

        examAttemptService.setClock(Clock.fixed(t0, ZoneOffset.UTC));
        submissionService.setClock(Clock.fixed(t0, ZoneOffset.UTC));

        MvcResult startRes = mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/start")
                        .header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isCreated()).andReturn();
        JsonNode startData = objectMapper.readTree(startRes.getResponse().getContentAsString()).at("/data");
        UUID attemptId = UUID.fromString(startData.at("/attemptId").asText());
        Long eq1 = startData.at("/questions/0/id").asLong();
        Long eq1Correct = startData.at("/questions/0/options/0/id").asLong();
        Long eq1Wrong = startData.at("/questions/0/options/1/id").asLong();
        Long eq2 = startData.at("/questions/1/id").asLong();
        Long eq2Correct = startData.at("/questions/1/options/0/id").asLong();

        // At t0 + 5s: Student saves Q1 = wrong option online (seq=1)
        submissionService.setClock(Clock.fixed(t0.plusSeconds(5), ZoneOffset.UTC));
        mockMvc.perform(put("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/" + attemptId + "/answers")
                        .header("Authorization", "Bearer " + studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AutosaveAnswersRequest(List.of(
                                new AutosaveAnswerItem(eq1, List.of(eq1Wrong), null, null, 1L))))))
                .andExpect(status().isOk());

        // Student's 4G drops for 40 seconds (t0 + 45s, safely within 60s D-014 grace);
        // Offline queue accumulates Q1 changed to eq1Correct (seq=3) and Q2 = eq2Correct (seq=1) and replays on reconnect!
        submissionService.setClock(Clock.fixed(t0.plusSeconds(45), ZoneOffset.UTC));
        mockMvc.perform(put("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/" + attemptId + "/answers")
                        .header("Authorization", "Bearer " + studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AutosaveAnswersRequest(List.of(
                                new AutosaveAnswerItem(eq1, List.of(eq1Correct), null, null, 3L),
                                new AutosaveAnswerItem(eq2, List.of(eq2Correct), null, null, 1L))))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.answersDraft['" + eq1 + "'].o[0]").value(eq1Correct))
                .andExpect(jsonPath("$.data.answersDraft['" + eq2 + "'].o[0]").value(eq2Correct));

        // Submit at t0 + 50s -> both replayed answers score full marks (5.00 + 5.00 = 10.00)!
        submissionService.setClock(Clock.fixed(t0.plusSeconds(50), ZoneOffset.UTC));
        mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/" + attemptId + "/submit")
                        .header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("GRADED"))
                .andExpect(jsonPath("$.data.answeredQuestionCount").value(2));

        BigDecimal finalScore = jdbcTemplate.queryForObject("SELECT final_score FROM exam_attempts WHERE id = ?", BigDecimal.class, attemptId);
        assertThat(finalScore).isEqualByComparingTo("10.00");
    }

    // ==================== Helpers ====================

    private UUID createAndPublishCourse(String teacherToken, String title, String slug) throws Exception {
        MvcResult cRes = mockMvc.perform(post("/api/v1/teacher/courses")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateCourseRequest(
                                title, slug, "وصف", CourseGradeLevel.SEC_3, null, 10000, "EGP"))))
                .andExpect(status().isCreated()).andReturn();
        UUID courseId = UUID.fromString(objectMapper.readTree(cRes.getResponse().getContentAsString()).at("/data/id").asText());
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/submit").header("Authorization", "Bearer " + teacherToken)).andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/approve").header("Authorization", "Bearer " + teacherToken)).andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/publish").header("Authorization", "Bearer " + teacherToken)).andExpect(status().isOk());
        return courseId;
    }

    private UUID createQuestion(String teacherToken, QuestionType type, String prompt, List<QuestionOptionRequest> opts) throws Exception {
        CreateQuestionRequest req = new CreateQuestionRequest(
                type, prompt, null, new BigDecimal("5.00"), "شرح",
                ExplanationPolicy.AFTER_SUBMISSION, "عام", "مادة", QuestionDifficulty.MEDIUM, List.of("عام"), opts);
        MvcResult res = mockMvc.perform(post("/api/v1/teacher/questions")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated()).andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/id").asText());
    }

    private UUID createAndPublishExam(
            String teacherToken, UUID courseId, Instant startsAt, Instant endsAt, int durationMin, List<UUID> qIds) throws Exception {
        CreateExamRequest req = new CreateExamRequest(
                courseId, null, "امتحان تنافسي", "تعليمات", startsAt, endsAt, durationMin, 1, ExamResultPolicy.IMMEDIATE, false, BigDecimal.ZERO);
        MvcResult res = mockMvc.perform(post("/api/v1/teacher/assessments/exams")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated()).andReturn();
        UUID examId = UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/id").asText());

        List<AddExamQuestionRequest> items = new ArrayList<>();
        for (int i = 0; i < qIds.size(); i++) {
            items.add(new AddExamQuestionRequest(qIds.get(i), new BigDecimal("5.00"), i));
        }
        mockMvc.perform(post("/api/v1/teacher/assessments/" + examId + "/questions/batch")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new BatchAddExamQuestionsRequest(items))))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/v1/teacher/assessments/" + examId + "/publish")
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isOk());
        return examId;
    }

    private String login(String phone, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(phone, password))))
                .andExpect(status().isOk()).andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/accessToken/accessToken").asText();
    }
}
