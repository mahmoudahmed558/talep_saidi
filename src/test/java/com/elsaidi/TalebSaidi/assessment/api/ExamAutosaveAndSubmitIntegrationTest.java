package com.elsaidi.TalebSaidi.assessment.api;

import com.elsaidi.TalebSaidi.assessment.application.ExamAttemptAutoSubmitScheduler;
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
import com.elsaidi.TalebSaidi.common.concurrency.ShedLockLeaseManager;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@TestPropertySource(properties = "app.assessment.auto-submit-enabled=false")
@EnabledIf("isPostgres18Available")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@DisplayName("ASM-010 & ASM-012: Autosave JSONB, Out-of-Order, Late Grace, Double-Submit & Concurrent Scheduler Integration Tests")
class ExamAutosaveAndSubmitIntegrationTest {

    private static Postgres18TestServer postgres;

    @Autowired private WebApplicationContext webApplicationContext;
    @Autowired private UserLifecycleService userLifecycleService;
    @Autowired private PasswordHashService passwordHashService;
    @Autowired private RateLimitStore rateLimitStore;
    @Autowired private EnrollmentRepository enrollmentRepository;
    @Autowired private VideoAssetRepository videoAssetRepository;
    @Autowired private ExamAttemptService examAttemptService;
    @Autowired private ExamAttemptSubmissionService submissionService;
    @Autowired private ExamAttemptAutoSubmitScheduler autoSubmitScheduler;
    @Autowired private ShedLockLeaseManager shedLockLeaseManager;
    @Autowired private JdbcTemplate jdbcTemplate;

    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

    private static boolean fixtureReady = false;
    private static UUID teacherId;
    private static String teacherToken;
    private static final List<UUID> studentIds = new ArrayList<>();
    private static final List<String> studentTokens = new ArrayList<>();
    private static UUID courseId;
    private static UUID lessonId;
    private static UUID mcqQuestionId;
    private static UUID essayQuestionId;

    static boolean isPostgres18Available() {
        return Postgres18TestServer.isAvailable();
    }

    @BeforeAll
    static void startPostgres() {
        fixtureReady = false;
        studentIds.clear();
        studentTokens.clear();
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
    void restoreClocks() {
        examAttemptService.setClock(Clock.systemUTC());
        submissionService.setClock(Clock.systemUTC());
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

            userLifecycleService.createAccount("010" + runId + "01", "asm10-admin-" + runId + "@test.com", hash, "Super Admin", UserRole.SUPER_ADMIN, true);
            String adminToken = loginAndGetToken("010" + runId + "01", pass);

            UserAccountView teacher = userLifecycleService.createAccount("010" + runId + "02", "asm10-t-" + runId + "@test.com", hash, "أستاذ الكيمياء", UserRole.TEACHER, true);
            teacherId = teacher.id();
            teacherToken = loginAndGetToken("010" + runId + "02", pass);

            mockMvc.perform(post("/api/v1/admin/teachers")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                    teacherId, "مستر الكيمياء", "chem-asm10-" + runId, "كيمياء", "نبذة", 5000, 10))))
                    .andExpect(status().isCreated());

            MvcResult cRes = mockMvc.perform(post("/api/v1/teacher/courses")
                            .header("Authorization", "Bearer " + teacherToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateCourseRequest(
                                    "كيمياء عضوية 3ث", "chem-org-" + runId, "شرح الكيمياء", CourseGradeLevel.SEC_3, "covers/chem.jpg", 18000, "EGP"))))
                    .andExpect(status().isCreated())
                    .andReturn();
            courseId = UUID.fromString(objectMapper.readTree(cRes.getResponse().getContentAsString()).at("/data/id").asText());

            MvcResult sRes = mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/sections")
                            .header("Authorization", "Bearer " + teacherToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateSectionRequest("الباب الأول", 0))))
                    .andExpect(status().isCreated())
                    .andReturn();
            UUID secId = UUID.fromString(objectMapper.readTree(sRes.getResponse().getContentAsString()).at("/data/id").asText());

            VideoAsset va = VideoAsset.createPendingUpload(UUID.randomUUID(), teacherId, "mock", "mock-va10-" + runId, "فيديو", teacherId);
            va.markReady(900);
            va = videoAssetRepository.saveAndFlush(va);

            MvcResult lRes = mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/sections/" + secId + "/lessons")
                            .header("Authorization", "Bearer " + teacherToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateLessonRequest("الألكانات", "شرح", 0, false, 5, va.getId()))))
                    .andExpect(status().isCreated())
                    .andReturn();
            lessonId = UUID.fromString(objectMapper.readTree(lRes.getResponse().getContentAsString()).at("/data/id").asText());

            mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/lessons/" + lessonId + "/submit").header("Authorization", "Bearer " + teacherToken)).andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/lessons/" + lessonId + "/approve").header("Authorization", "Bearer " + teacherToken)).andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/lessons/" + lessonId + "/publish").header("Authorization", "Bearer " + teacherToken)).andExpect(status().isOk());

            mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/submit").header("Authorization", "Bearer " + teacherToken)).andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/approve").header("Authorization", "Bearer " + teacherToken)).andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/publish").header("Authorization", "Bearer " + teacherToken)).andExpect(status().isOk());

            // Create 5 enrolled students for multi-student scheduler & concurrency tests
            for (int i = 0; i < 5; i++) {
                String phone = "010" + runId + String.format(Locale.ROOT, "1%d", i);
                UserAccountView s = userLifecycleService.createStudentAccount(
                        phone, "asm10-s" + i + "-" + runId + "@test.com", hash, "طالب " + i, GradeLevel.SEC_3, "أسيوط", "0106666000" + i, true);
                studentIds.add(s.id());
                studentTokens.add(loginAndGetToken(phone, pass));
                enrollmentRepository.saveAndFlush(Enrollment.createOpenEnded(s.id(), courseId, EnrollmentSource.CODE));
            }

            // Create 1 MCQ_SINGLE question + 1 ESSAY question in Question Bank
            mcqQuestionId = createBankQuestion(QuestionType.MCQ_SINGLE, "ما الصيغة العامة للألكانات؟",
                    List.of(new QuestionOptionRequest("CnH2n+2", true, 0), new QuestionOptionRequest("CnH2n", false, 1)));
            essayQuestionId = createBankQuestion(QuestionType.ESSAY, "علل: خمول الألكانات نسبياً؟", List.of());

            fixtureReady = true;
        }
    }

    @Test
    @Order(1)
    @DisplayName("ASM-010: Autosave JSONB patch, refresh/reconnect recovery, duplicate idempotency, out-of-order seq protection & validation")
    void test01_Autosave_RefreshRecovery_Duplicate_OutOfOrder() throws Exception {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        UUID examId = createAndPublishExam(now.minus(10, ChronoUnit.MINUTES), now.plus(2, ChronoUnit.HOURS), 30, 1, List.of(mcqQuestionId, essayQuestionId));

        // Start attempt for student 0
        MvcResult startRes = mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/start")
                        .header("Authorization", "Bearer " + studentTokens.get(0))
                        .header("Idempotency-Key", "autosave-t1"))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode startData = objectMapper.readTree(startRes.getResponse().getContentAsString()).at("/data");
        UUID attemptId = UUID.fromString(startData.at("/attemptId").asText());
        Long eqMcqId = startData.at("/questions/0/id").asLong();
        Long optAId = startData.at("/questions/0/options/0/id").asLong();
        Long optBId = startData.at("/questions/0/options/1/id").asLong();
        Long eqEssayId = startData.at("/questions/1/id").asLong();

        // 1. Initial save of MCQ (optA, seq=1) + Essay (seq=1)
        AutosaveAnswersRequest save1 = new AutosaveAnswersRequest(List.of(
                new AutosaveAnswerItem(eqMcqId, List.of(optAId), null, null, 1L),
                new AutosaveAnswerItem(eqEssayId, List.of(), "لأن جميع روابطها سيجما قوية", null, 1L)
        ));
        mockMvc.perform(put("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/" + attemptId + "/answers")
                        .header("Authorization", "Bearer " + studentTokens.get(0))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(save1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.savedQuestionIds", hasSize(2)))
                .andExpect(jsonPath("$.data.skippedOutOfOrderQuestionIds", hasSize(0)))
                .andExpect(jsonPath("$.data.recommendedDebounceMs").value(2000))
                .andExpect(jsonPath("$.data.recommendedAutosaveIntervalSeconds").value(25))
                .andExpect(jsonPath("$.data.answersDraft['" + eqMcqId + "'].o[0]").value(optAId));

        // 2. Duplicate retry of save1 -> idempotent 200 OK
        mockMvc.perform(put("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/" + attemptId + "/answers")
                        .header("Authorization", "Bearer " + studentTokens.get(0))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(save1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.savedQuestionIds", hasSize(2)));

        // 3. Newer update for MCQ: student switches to optB (seq=3)
        AutosaveAnswersRequest saveNewer = new AutosaveAnswersRequest(List.of(
                new AutosaveAnswerItem(eqMcqId, List.of(optBId), null, null, 3L)
        ));
        mockMvc.perform(put("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/" + attemptId + "/answers")
                        .header("Authorization", "Bearer " + studentTokens.get(0))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(saveNewer)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.answersDraft['" + eqMcqId + "'].o[0]").value(optBId));

        // 4. Out-of-order stale packet (seq=2 with optA) arrives late -> MUST NOT overwrite optB (seq=3)!
        AutosaveAnswersRequest saveStale = new AutosaveAnswersRequest(List.of(
                new AutosaveAnswerItem(eqMcqId, List.of(optAId), null, null, 2L)
        ));
        mockMvc.perform(put("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/" + attemptId + "/answers")
                        .header("Authorization", "Bearer " + studentTokens.get(0))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(saveStale)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.savedQuestionIds", hasSize(0)))
                .andExpect(jsonPath("$.data.skippedOutOfOrderQuestionIds[0]").value(eqMcqId))
                .andExpect(jsonPath("$.data.answersDraft['" + eqMcqId + "'].o[0]").value(optBId));

        // 5. Refresh/Reconnect recovery via GET /attempts/{attemptId} returns both MCQ (optB) & Essay intact
        mockMvc.perform(get("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/" + attemptId)
                        .header("Authorization", "Bearer " + studentTokens.get(0)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.answersDraft['" + eqMcqId + "'].o[0]").value(optBId))
                .andExpect(jsonPath("$.data.answersDraft['" + eqEssayId + "'].t").value("لأن جميع روابطها سيجما قوية"));

        // 6. Pure heartbeat (empty answers list) succeeds without wiping saved draft
        mockMvc.perform(put("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/" + attemptId + "/answers")
                        .header("Authorization", "Bearer " + studentTokens.get(0))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"answers\":[]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.answersDraft['" + eqMcqId + "'].o[0]").value(optBId));

        // 7. Invalid foreign optionId rejected with 400 GEN-002
        AutosaveAnswersRequest invalidOpt = new AutosaveAnswersRequest(List.of(
                new AutosaveAnswerItem(eqMcqId, List.of(9999999L), null, null, 4L)
        ));
        mockMvc.perform(put("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/" + attemptId + "/answers")
                        .header("Authorization", "Bearer " + studentTokens.get(0))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalidOpt)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("GEN-002"));
    }

    @Test
    @Order(2)
    @DisplayName("ASM-010 & D-014: Late autosave grace boundaries (+3s/+5s OK, +6s REJECTED), IDOR 404, and 60s disconnect auto-submit")
    void test02_LateGraceBoundaries_IDOR_AndDisconnectTimeout() throws Exception {
        Instant realNow = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Instant windowStart = realNow.minus(1, ChronoUnit.HOURS);
        Instant windowEnd = realNow.plus(2, ChronoUnit.HOURS);
        UUID examId = createAndPublishExam(windowStart, windowEnd, 20, 1, List.of(mcqQuestionId));

        // Pin start at windowStart + 10m -> deadline = start + 20m
        Instant tStart = windowStart.plus(10, ChronoUnit.MINUTES);
        Instant deadline = tStart.plus(20, ChronoUnit.MINUTES);
        examAttemptService.setClock(Clock.fixed(tStart, ZoneOffset.UTC));
        submissionService.setClock(Clock.fixed(tStart, ZoneOffset.UTC));

        MvcResult startRes = mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/start")
                        .header("Authorization", "Bearer " + studentTokens.get(0))
                        .header("Idempotency-Key", "grace-t2-s0"))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode startData = objectMapper.readTree(startRes.getResponse().getContentAsString()).at("/data");
        UUID attemptId = UUID.fromString(startData.at("/attemptId").asText());
        Long eqMcqId = startData.at("/questions/0/id").asLong();
        Long optAId = startData.at("/questions/0/options/0/id").asLong();
        Long optBId = startData.at("/questions/0/options/1/id").asLong();

        // Cross-student IDOR: student 1 cannot autosave student 0's attempt (404 ASM-010)
        mockMvc.perform(put("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/" + attemptId + "/answers")
                        .header("Authorization", "Bearer " + studentTokens.get(1))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AutosaveAnswersRequest(List.of(
                                new AutosaveAnswerItem(eqMcqId, List.of(optAId), null, null, 1L))))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ASM-010"));

        // Keep last_seen_at fresh right before deadline (deadline - 10s) so disconnect timeout doesn't trigger
        jdbcTemplate.update("UPDATE exam_attempts SET last_seen_at = ? WHERE id = ?",
                java.sql.Timestamp.from(deadline.minusSeconds(10)), attemptId);

        // 1. Inside 5s grace (+3s): ACCEPTED
        submissionService.setClock(Clock.fixed(deadline.plusSeconds(3), ZoneOffset.UTC));
        mockMvc.perform(put("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/" + attemptId + "/answers")
                        .header("Authorization", "Bearer " + studentTokens.get(0))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AutosaveAnswersRequest(List.of(
                                new AutosaveAnswerItem(eqMcqId, List.of(optAId), null, null, 1L))))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.inGraceWindow").value(true));

        // 2. Exact end of 5s grace (+5s inclusive): ACCEPTED
        submissionService.setClock(Clock.fixed(deadline.plusSeconds(5), ZoneOffset.UTC));
        mockMvc.perform(put("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/" + attemptId + "/answers")
                        .header("Authorization", "Bearer " + studentTokens.get(0))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AutosaveAnswersRequest(List.of(
                                new AutosaveAnswerItem(eqMcqId, List.of(optAId), null, null, 2L))))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.inGraceWindow").value(true));

        // 3. Past 5s grace (+6s): REJECTED (400 BIZ-007) and optB is NOT written
        submissionService.setClock(Clock.fixed(deadline.plusSeconds(6), ZoneOffset.UTC));
        mockMvc.perform(put("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/" + attemptId + "/answers")
                        .header("Authorization", "Bearer " + studentTokens.get(0))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AutosaveAnswersRequest(List.of(
                                new AutosaveAnswerItem(eqMcqId, List.of(optBId), null, null, 3L))))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BIZ-007"));

        String persistedDraft = jdbcTemplate.queryForObject(
                "SELECT answers_draft::text FROM exam_attempts WHERE id = ?", String.class, attemptId);
        JsonNode persistedOptions = objectMapper.readTree(persistedDraft).path(String.valueOf(eqMcqId)).path("o");
        List<Long> savedOptionIds = new ArrayList<>();
        persistedOptions.forEach(n -> savedOptionIds.add(n.asLong()));
        assertThat(savedOptionIds).contains(optAId);
        assertThat(savedOptionIds).doesNotContain(optBId);

        // 4. D-014 60-second disconnect timeout test on Student 1
        examAttemptService.setClock(Clock.fixed(tStart, ZoneOffset.UTC));
        submissionService.setClock(Clock.fixed(tStart, ZoneOffset.UTC));
        MvcResult s1Start = mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/start")
                        .header("Authorization", "Bearer " + studentTokens.get(1))
                        .header("Idempotency-Key", "disconnect-t2-s1"))
                .andExpect(status().isCreated())
                .andReturn();
        UUID s1AttemptId = UUID.fromString(objectMapper.readTree(s1Start.getResponse().getContentAsString()).at("/data/attemptId").asText());

        // Student 1 saves optA at tStart + 15s
        submissionService.setClock(Clock.fixed(tStart.plusSeconds(15), ZoneOffset.UTC));
        mockMvc.perform(put("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/" + s1AttemptId + "/answers")
                        .header("Authorization", "Bearer " + studentTokens.get(1))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AutosaveAnswersRequest(List.of(
                                new AutosaveAnswerItem(eqMcqId, List.of(optAId), null, null, 1L))))))
                .andExpect(status().isOk());

        // Student 1 disconnects for 65 seconds (tStart + 80s > tStart + 15s + 60s) -> auto-submitted & blocked with 400 BIZ-008!
        submissionService.setClock(Clock.fixed(tStart.plusSeconds(80), ZoneOffset.UTC));
        mockMvc.perform(put("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/" + s1AttemptId + "/answers")
                        .header("Authorization", "Bearer " + studentTokens.get(1))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AutosaveAnswersRequest(List.of(
                                new AutosaveAnswerItem(eqMcqId, List.of(optBId), null, null, 2L))))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BIZ-008"));

        // Verify DB committed DISCONNECT_TIMEOUT and preserved optA in attempt_answers
        String dbReason = jdbcTemplate.queryForObject("SELECT submit_reason FROM exam_attempts WHERE id = ?", String.class, s1AttemptId);
        String dbStatus = jdbcTemplate.queryForObject("SELECT status FROM exam_attempts WHERE id = ?", String.class, s1AttemptId);
        Integer materializedCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM attempt_answers WHERE attempt_id = ?", Integer.class, s1AttemptId);
        assertThat(dbReason).isEqualTo("DISCONNECT_TIMEOUT");
        assertThat(dbStatus).isEqualTo("GRADED");
        assertThat(materializedCount).isEqualTo(1);
    }

    @Test
    @Order(3)
    @DisplayName("ASM-012: Atomic submit captures last finalAnswers, routes essay to PENDING_MANUAL, and survives 12-thread double-submit storm")
    void test03_AtomicSubmit_LastAnswerCapture_AndDoubleSubmitConcurrency() throws Exception {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);

        // Part A: Essay + MCQ exam -> routes to PENDING_MANUAL and captures both autosaved & finalAnswers
        UUID mixedExamId = createAndPublishExam(now.minus(5, ChronoUnit.MINUTES), now.plus(2, ChronoUnit.HOURS), 30, 1, List.of(mcqQuestionId, essayQuestionId));
        MvcResult startMixed = mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/assessments/" + mixedExamId + "/attempts/start")
                        .header("Authorization", "Bearer " + studentTokens.get(0))
                        .header("Idempotency-Key", "submit-mixed-1"))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode mixedData = objectMapper.readTree(startMixed.getResponse().getContentAsString()).at("/data");
        UUID mixedAttemptId = UUID.fromString(mixedData.at("/attemptId").asText());
        Long eqMcqId = mixedData.at("/questions/0/id").asLong();
        Long optAId = mixedData.at("/questions/0/options/0/id").asLong();
        Long eqEssayId = mixedData.at("/questions/1/id").asLong();

        // Autosave Q1 only
        mockMvc.perform(put("/api/v1/student/courses/" + courseId + "/assessments/" + mixedExamId + "/attempts/" + mixedAttemptId + "/answers")
                        .header("Authorization", "Bearer " + studentTokens.get(0))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AutosaveAnswersRequest(List.of(
                                new AutosaveAnswerItem(eqMcqId, List.of(optAId), null, null, 1L))))))
                .andExpect(status().isOk());

        // Submit passing Q2's last-second essay text in finalAnswers -> zero lost answers!
        SubmitExamAttemptRequest submitReq = new SubmitExamAttemptRequest(List.of(
                new AutosaveAnswerItem(eqEssayId, List.of(), "الإجابة الأخيرة قبل التسليم", null, 1L)
        ));
        mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/assessments/" + mixedExamId + "/attempts/" + mixedAttemptId + "/submit")
                        .header("Authorization", "Bearer " + studentTokens.get(0))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(submitReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING_MANUAL"))
                .andExpect(jsonPath("$.data.submitReason").value("STUDENT"))
                .andExpect(jsonPath("$.data.alreadySubmitted").value(false))
                .andExpect(jsonPath("$.data.totalQuestionCount").value(2))
                .andExpect(jsonPath("$.data.answeredQuestionCount").value(2));

        // Repeated HTTP submit returns exact same finalized result with alreadySubmitted=true
        mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/assessments/" + mixedExamId + "/attempts/" + mixedAttemptId + "/submit")
                        .header("Authorization", "Bearer " + studentTokens.get(0)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.alreadySubmitted").value(true))
                .andExpect(jsonPath("$.data.status").value("PENDING_MANUAL"))
                .andExpect(jsonPath("$.data.answeredQuestionCount").value(2));

        // Autosave after submission MUST fail with 400 BIZ-006 EXAM_ALREADY_SUBMITTED
        mockMvc.perform(put("/api/v1/student/courses/" + courseId + "/assessments/" + mixedExamId + "/attempts/" + mixedAttemptId + "/answers")
                        .header("Authorization", "Bearer " + studentTokens.get(0))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"answers\":[]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BIZ-006"));

        // Part B: 12-thread concurrent double-submit storm on an objective-only exam
        UUID objExamId = createAndPublishExam(now.minus(5, ChronoUnit.MINUTES), now.plus(2, ChronoUnit.HOURS), 30, 1, List.of(mcqQuestionId));
        AuthenticatedUser student0 = new AuthenticatedUser(studentIds.get(0), PlatformRoles.STUDENT, UUID.randomUUID());
        StudentExamAttemptView objAttempt = examAttemptService.startAttempt(courseId, objExamId, "double-submit-storm", null, student0);
        Long objQId = objAttempt.questions().get(0).id();
        Long objOptId = objAttempt.questions().get(0).options().get(0).id();

        submissionService.autosaveAnswers(courseId, objExamId, objAttempt.attemptId(),
                new AutosaveAnswersRequest(List.of(new AutosaveAnswerItem(objQId, List.of(objOptId), null, null, 1L))),
                student0);

        int threads = 12;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch fire = new CountDownLatch(1);
        List<Future<SubmitExamAttemptView>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                fire.await(5, TimeUnit.SECONDS);
                return submissionService.submitAttempt(courseId, objExamId, objAttempt.attemptId(), null, student0);
            }));
        }
        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        fire.countDown();

        int firstSubmitCount = 0;
        int replaySubmitCount = 0;
        Set<Instant> submittedAts = new HashSet<>();
        for (Future<SubmitExamAttemptView> f : futures) {
            SubmitExamAttemptView v = f.get(15, TimeUnit.SECONDS);
            assertThat(v.status().name()).isEqualTo("GRADED");
            assertThat(v.submitReason().name()).isEqualTo("STUDENT");
            assertThat(v.answeredQuestionCount()).isEqualTo(1);
            submittedAts.add(v.submittedAt());
            if (v.alreadySubmitted()) {
                replaySubmitCount++;
            } else {
                firstSubmitCount++;
            }
        }
        pool.shutdownNow();

        assertThat(firstSubmitCount).isEqualTo(1);
        assertThat(replaySubmitCount).isEqualTo(threads - 1);
        assertThat(submittedAts).hasSize(1);

        Integer answerRows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM attempt_answers WHERE attempt_id = ?", Integer.class, objAttempt.attemptId());
        Integer auditRows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE action = 'EXAM_ATTEMPT_SUBMITTED' AND entity_id = ?",
                Integer.class, objAttempt.attemptId().toString());
        assertThat(answerRows).isEqualTo(1);
        assertThat(auditRows).isEqualTo(1);
    }

    @Test
    @Order(4)
    @DisplayName("ASM-012: ShedLock single-leader exclusion, SKIP LOCKED concurrent auto-submit batches (TIMEOUT & DISCONNECT_TIMEOUT), and student-vs-scheduler race")
    void test04_ShedLock_SkipLockedParallelWorkers_AndSubmitRace() throws Exception {
        Instant base = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        UUID examId = createAndPublishExam(base.minus(1, ChronoUnit.HOURS), base.plus(2, ChronoUnit.HOURS), 20, 1, List.of(mcqQuestionId));

        // 4A. Verify ShedLock mutual exclusion on PostgreSQL shedlock table
        Instant lockNow = base;
        boolean nodeAAcquired = shedLockLeaseManager.tryAcquire(
                ExamAttemptAutoSubmitScheduler.SHEDLOCK_NAME, Duration.ofSeconds(45), lockNow, "node-A");
        assertThat(nodeAAcquired).isTrue();

        // While Node A holds unexpired lease, Node B MUST skip (returns -1)
        int nodeBResult = autoSubmitScheduler.runScheduledAutoSubmit(lockNow.plusSeconds(10), "node-B");
        assertThat(nodeBResult).isEqualTo(-1);

        // After Node A releases lease, Node B can acquire and run cleanly
        shedLockLeaseManager.release(ExamAttemptAutoSubmitScheduler.SHEDLOCK_NAME, lockNow.plusSeconds(11), Duration.ZERO, "node-A");
        int nodeBAfterRelease = autoSubmitScheduler.runScheduledAutoSubmit(lockNow.plusSeconds(12), "node-B");
        assertThat(nodeBAfterRelease).isGreaterThanOrEqualTo(0);

        // 4B. Create 4 attempts across students 0..3:
        //     - Students 0 & 1: deadline-expired (TIMEOUT)
        //     - Students 2 & 3: disconnected > 60s on scheduled EXAM (DISCONNECT_TIMEOUT)
        Instant tStart = base.minus(30, ChronoUnit.MINUTES);
        examAttemptService.setClock(Clock.fixed(tStart, ZoneOffset.UTC));
        submissionService.setClock(Clock.fixed(tStart, ZoneOffset.UTC));

        List<UUID> expiredAttemptIds = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            AuthenticatedUser st = new AuthenticatedUser(studentIds.get(i), PlatformRoles.STUDENT, UUID.randomUUID());
            StudentExamAttemptView av = examAttemptService.startAttempt(courseId, examId, "sched-batch-" + i, null, st);
            Long qId = av.questions().get(0).id();
            Long optId = av.questions().get(0).options().get(0).id();
            submissionService.autosaveAnswers(courseId, examId, av.attemptId(),
                    new AutosaveAnswersRequest(List.of(new AutosaveAnswerItem(qId, List.of(optId), null, null, 1L))), st);
            expiredAttemptIds.add(av.attemptId());
        }

        // Make attempts 2 & 3 still within deadline (+30m from base), but last_seen_at = 2 minutes ago -> DISCONNECT_TIMEOUT
        Instant sweepNow = base;
        for (int i = 2; i < 4; i++) {
            jdbcTemplate.update(
                    "UPDATE exam_attempts SET deadline_at = ?, last_seen_at = ? WHERE id = ?",
                    java.sql.Timestamp.from(sweepNow.plus(30, ChronoUnit.MINUTES)),
                    java.sql.Timestamp.from(sweepNow.minusSeconds(120)),
                    expiredAttemptIds.get(i));
        }
        // Attempts 0 & 1 have deadline_at = tStart + 20m = base - 10m (past deadline + 5s) -> TIMEOUT!

        // Fire 2 concurrent SKIP LOCKED batch workers (batchSize = 2 each) simultaneously
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch fire = new CountDownLatch(1);
        List<Future<Integer>> workerFutures = new ArrayList<>();
        for (int w = 0; w < 2; w++) {
            workerFutures.add(pool.submit(() -> {
                ready.countDown();
                fire.await(5, TimeUnit.SECONDS);
                return submissionService.processExpiredAttemptsBatch(sweepNow, 2);
            }));
        }
        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        fire.countDown();

        int processedWorker1 = workerFutures.get(0).get(15, TimeUnit.SECONDS);
        int processedWorker2 = workerFutures.get(1).get(15, TimeUnit.SECONDS);
        pool.shutdownNow();

        // Both workers combined processed all 4 expired attempts with zero overlap
        assertThat(processedWorker1 + processedWorker2).isEqualTo(4);

        for (int i = 0; i < 4; i++) {
            UUID aid = expiredAttemptIds.get(i);
            String expectedReason = i < 2 ? "TIMEOUT" : "DISCONNECT_TIMEOUT";
            String actualReason = jdbcTemplate.queryForObject("SELECT submit_reason FROM exam_attempts WHERE id = ?", String.class, aid);
            String actualStatus = jdbcTemplate.queryForObject("SELECT status FROM exam_attempts WHERE id = ?", String.class, aid);
            Integer ansCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM attempt_answers WHERE attempt_id = ?", Integer.class, aid);
            assertThat(actualReason).isEqualTo(expectedReason);
            assertThat(actualStatus).isEqualTo("GRADED");
            assertThat(ansCount).isEqualTo(1);
        }

        // 4C. Race between Student 4 manual Submit and Auto-Submit Scheduler at the exact same millisecond
        AuthenticatedUser student4 = new AuthenticatedUser(studentIds.get(4), PlatformRoles.STUDENT, UUID.randomUUID());
        examAttemptService.setClock(Clock.fixed(tStart, ZoneOffset.UTC));
        submissionService.setClock(Clock.fixed(tStart, ZoneOffset.UTC));
        StudentExamAttemptView s4Attempt = examAttemptService.startAttempt(courseId, examId, "race-submit-sched", null, student4);
        Long s4QId = s4Attempt.questions().get(0).id();
        Long s4OptId = s4Attempt.questions().get(0).options().get(0).id();
        submissionService.autosaveAnswers(courseId, examId, s4Attempt.attemptId(),
                new AutosaveAnswersRequest(List.of(new AutosaveAnswerItem(s4QId, List.of(s4OptId), null, null, 1L))), student4);

        // Move clock past deadline+5s so both student submit and scheduler race for finalization
        submissionService.setClock(Clock.fixed(sweepNow, ZoneOffset.UTC));
        ExecutorService racePool = Executors.newFixedThreadPool(4);
        CountDownLatch raceReady = new CountDownLatch(4);
        CountDownLatch raceFire = new CountDownLatch(1);
        List<Future<?>> raceFutures = new ArrayList<>();

        for (int i = 0; i < 2; i++) {
            raceFutures.add(racePool.submit(() -> {
                raceReady.countDown();
                raceFire.await(5, TimeUnit.SECONDS);
                return submissionService.submitAttempt(courseId, examId, s4Attempt.attemptId(), null, student4);
            }));
        }
        for (int i = 0; i < 2; i++) {
            final String node = "race-node-" + i;
            raceFutures.add(racePool.submit(() -> {
                raceReady.countDown();
                raceFire.await(5, TimeUnit.SECONDS);
                return autoSubmitScheduler.runScheduledAutoSubmit(sweepNow, node);
            }));
        }
        assertThat(raceReady.await(5, TimeUnit.SECONDS)).isTrue();
        raceFire.countDown();
        for (Future<?> f : raceFutures) {
            f.get(15, TimeUnit.SECONDS);
        }
        racePool.shutdownNow();

        Integer s4AnswerCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM attempt_answers WHERE attempt_id = ?", Integer.class, s4Attempt.attemptId());
        Integer s4AuditCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE action = 'EXAM_ATTEMPT_SUBMITTED' AND entity_id = ?",
                Integer.class, s4Attempt.attemptId().toString());
        assertThat(s4AnswerCount).isEqualTo(1);
        assertThat(s4AuditCount).isEqualTo(1);
    }

    // ==================== Helpers ====================

    private UUID createBankQuestion(QuestionType type, String text, List<QuestionOptionRequest> options) throws Exception {
        CreateQuestionRequest req = new CreateQuestionRequest(
                type, text, null, new BigDecimal("5.00"), "شرح",
                ExplanationPolicy.AFTER_SUBMISSION, "عضوية", "كيمياء", QuestionDifficulty.MEDIUM, List.of("كيمياء"), options);
        MvcResult res = mockMvc.perform(post("/api/v1/teacher/questions")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/id").asText());
    }

    private UUID createAndPublishExam(Instant startsAt, Instant endsAt, int durationMin, int maxAttempts, List<UUID> bankQuestionIds) throws Exception {
        CreateExamRequest req = new CreateExamRequest(
                courseId, null, "امتحان كيمياء " + UUID.randomUUID().toString().substring(0, 6),
                "تعليمات", startsAt, endsAt, durationMin, maxAttempts, ExamResultPolicy.IMMEDIATE, false, BigDecimal.ZERO);
        MvcResult cRes = mockMvc.perform(post("/api/v1/teacher/assessments/exams")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andReturn();
        UUID examId = UUID.fromString(objectMapper.readTree(cRes.getResponse().getContentAsString()).at("/data/id").asText());

        List<AddExamQuestionRequest> items = new ArrayList<>();
        for (int i = 0; i < bankQuestionIds.size(); i++) {
            items.add(new AddExamQuestionRequest(bankQuestionIds.get(i), new BigDecimal("5.00"), i));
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
