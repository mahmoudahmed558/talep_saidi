package com.elsaidi.TalebSaidi.quality;

import com.elsaidi.TalebSaidi.assessment.api.AddExamQuestionRequest;
import com.elsaidi.TalebSaidi.assessment.api.AutosaveAnswerItem;
import com.elsaidi.TalebSaidi.assessment.api.AutosaveAnswersRequest;
import com.elsaidi.TalebSaidi.assessment.api.BatchAddExamQuestionsRequest;
import com.elsaidi.TalebSaidi.assessment.api.CreateExamRequest;
import com.elsaidi.TalebSaidi.assessment.api.CreateQuestionRequest;
import com.elsaidi.TalebSaidi.assessment.api.QuestionOptionRequest;
import com.elsaidi.TalebSaidi.assessment.domain.ExamResultPolicy;
import com.elsaidi.TalebSaidi.assessment.domain.ExplanationPolicy;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionDifficulty;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionType;
import com.elsaidi.TalebSaidi.catalog.api.CreateCourseRequest;
import com.elsaidi.TalebSaidi.catalog.domain.CourseGradeLevel;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.identity.api.LoginRequest;
import com.elsaidi.TalebSaidi.identity.api.UserAccountView;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.GradeLevel;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.teacherspace.api.CreateTeacherSpaceRequest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.availability.AvailabilityChangeEvent;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.CacheManager;
import org.springframework.context.ApplicationContext;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Automated Chaos & Resilience Verification Suite (QA-013, OPS-006, OPS-008).
 *
 * <p>Simulates real infrastructure faults against PostgreSQL 18.6:
 * <ol>
 *   <li>Total Redis Outage (port 1 unreachable) during student login, exam start, autosave, and submit.</li>
 *   <li>Database Slow Query / Runaway Statement aborted cleanly by PostgreSQL {@code statement_timeout}.</li>
 *   <li>Stateless Instance Crash / Failover mid-exam preserving {@code IN_PROGRESS} JSONB draft.</li>
 *   <li>Actuator Readiness vs Liveness isolation & Prometheus / Custom Business Metrics protection.</li>
 * </ol>
 */
@SpringBootTest
@TestPropertySource(properties = {
        "spring.data.redis.host=127.0.0.1",
        "spring.data.redis.port=1",
        "spring.data.redis.timeout=150ms",
        "app.assessment.auto-submit-enabled=false"
})
@EnabledIf("isPostgres18Available")
@DisplayName("QA-013, OPS-006 & OPS-008: Chaos Engineering, Fail-Open Resilience, Readiness/Liveness & Metrics Suite")
class ChaosAndResilienceIntegrationTest {

    private static Postgres18TestServer postgres;
    private static final String PASSWORD = "ChaosSafe@Password2026";

    @Autowired private WebApplicationContext webApplicationContext;
    @Autowired private ApplicationContext applicationContext;
    @Autowired private UserLifecycleService userLifecycleService;
    @Autowired private PasswordHashService passwordHashService;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private TransactionTemplate transactionTemplate;
    @Autowired(required = false) private CacheManager cacheManager;
    @Autowired private MeterRegistry meterRegistry;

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

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    @Test
    @DisplayName("Chaos 1 & 3: Total Redis Outage + Mid-Exam Stateless Failover -> 0 5xx, Readiness UP, Draft Preserved & Graded")
    void chaos1And3_redisTotalOutageAndStatelessFailoverMidExam_zero5xxAndExactScore() throws Exception {
        String suffix = String.format("%06d", Math.floorMod(System.nanoTime(), 1_000_000L));
        String hash = passwordHashService.hash(PASSWORD);

        // 1. Verify Actuator liveness & readiness BOTH stay 200 UP despite Redis being completely unreachable (OPS-006)
        mockMvc.perform(get("/actuator/health/liveness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));

        mockMvc.perform(get("/actuator/health/readiness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));

        // 2. Super Admin dashboard reports DATABASE=UP and REDIS_CACHE=DEGRADED (Fail-Open active)
        String adminPhone = "01081" + suffix;
        userLifecycleService.createAccount(adminPhone, "chaos-admin-" + suffix + "@saidi.eg", hash, "مدير الطوارئ", UserRole.SUPER_ADMIN, true);
        String adminToken = login(adminPhone);

        mockMvc.perform(get("/api/v1/admin/health/dashboard")
                        .header("Authorization", "Bearer " + adminToken)
                        .header("X-Correlation-Id", "chaos-redis-check-" + suffix))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Correlation-Id", "chaos-redis-check-" + suffix))
                .andExpect(jsonPath("$.data.components[?(@.name == 'DATABASE')].status").value("UP"))
                .andExpect(jsonPath("$.data.components[?(@.name == 'REDIS_CACHE')].status").value("DEGRADED"));

        // 3. Provision Teacher, Published Course, Published Exam, and Enrolled Student while Redis is DOWN
        String teacherPhone = "01082" + suffix;
        UserAccountView teacher = userLifecycleService.createAccount(
                teacherPhone, "chaos-teacher-" + suffix + "@saidi.eg", hash, "أستاذ الصمود", UserRole.TEACHER, true);
        mockMvc.perform(post("/api/v1/admin/teachers")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                teacher.id(), "أستاذ الصمود", "chaos-slug-" + suffix, "فيزياء", "وصف", 500, 5))))
                .andExpect(status().isCreated());
        String teacherToken = login(teacherPhone);

        UUID courseId = createAndPublishCourse(teacherToken, "كورس المرونة", "chaos-course-" + suffix);
        UUID qId = createQuestion(teacherToken, "سؤال الفوضى: ما سرعة الضوء؟");
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        UUID examId = createAndPublishExam(teacherToken, courseId, now.minusSeconds(60), now.plusSeconds(1800), 20, List.of(qId));

        String studentPhone = "01083" + suffix;
        UserAccountView student = userLifecycleService.createStudentAccount(
                studentPhone, "chaos-student-" + suffix + "@saidi.eg", hash, "طالب الصمود", GradeLevel.SEC_3, "ASSIUT", null, true);
        jdbcTemplate.update("""
                INSERT INTO enrollments (id, student_id, course_id, source, status, starts_at)
                VALUES (?, ?, ?, 'MANUAL', 'ACTIVE', NOW() - INTERVAL '1 minute')
                """, UUID.randomUUID(), student.id(), courseId);
        String studentToken = login(studentPhone);

        // 4. Student starts attempt on "Instance 1" and autosaves draft
        MvcResult startRes = mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/start")
                        .header("Authorization", "Bearer " + studentToken)
                        .header("Idempotency-Key", "chaos-idem-" + suffix))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode startData = objectMapper.readTree(startRes.getResponse().getContentAsString()).at("/data");
        UUID attemptId = UUID.fromString(startData.at("/attemptId").asText());
        long eqId = startData.at("/questions/0/id").asLong();
        long correctOptId = startData.at("/questions/0/options/0/id").asLong();

        mockMvc.perform(put("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/" + attemptId + "/answers")
                        .header("Authorization", "Bearer " + studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AutosaveAnswersRequest(List.of(
                                new AutosaveAnswerItem(eqId, List.of(correctOptId), null, null, 1L))))))
                .andExpect(status().isOk());

        // 5. Simulate Instance 1 crash / rolling restart -> evict all local JVM caches and reconnect as if routed to Instance 2
        if (cacheManager != null) {
            cacheManager.getCacheNames().forEach(name -> Objects.requireNonNull(cacheManager.getCache(name)).clear());
        }

        // Student reconnects -> resumes exact same attemptId with saved draft intact!
        mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/start")
                        .header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.attemptId").value(attemptId.toString()))
                .andExpect(jsonPath("$.data.answersDraft['" + eqId + "'].o[0]").value(correctOptId));

        // 6. Submit attempt and verify full 5.00 score
        mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/" + attemptId + "/submit")
                        .header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("GRADED"));

        BigDecimal finalScore = jdbcTemplate.queryForObject("SELECT final_score FROM exam_attempts WHERE id = ?", BigDecimal.class, attemptId);
        assertThat(finalScore).isEqualByComparingTo("5.00");
    }

    @Test
    @DisplayName("Chaos 2: Database Slow Query aborted by PostgreSQL statement_timeout without exhausting HikariCP pool")
    void chaos2_slowDatabaseQuery_abortedByStatementTimeoutWithoutPoolExhaustion() throws Exception {
        long startMs = System.currentTimeMillis();
        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
            jdbcTemplate.execute("SET LOCAL statement_timeout = '200ms'");
            jdbcTemplate.execute("SELECT pg_sleep(2.0)");
        })).isInstanceOf(DataAccessException.class);
        long elapsedMs = System.currentTimeMillis() - startMs;

        // Proves PostgreSQL killed the slow query quickly (< 1500ms) instead of hanging threads for 2+ seconds
        assertThat(elapsedMs).isLessThan(1500L);

        // Immediately verify public catalog continues responding cleanly without connection pool starvation
        mockMvc.perform(get("/api/v1/courses?page=0&size=5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));
    }

    @Test
    @DisplayName("Chaos 4 (OPS-006 & OPS-008): Readiness flips to 503 when refusing traffic while Liveness stays 200 UP, and custom Micrometer gauges register")
    void chaos4_readinessVsLivenessIsolationAndOperationalMetrics_verified() throws Exception {
        try {
            AvailabilityChangeEvent.publish(applicationContext, ReadinessState.REFUSING_TRAFFIC);

            // Readiness MUST return 503 OUT_OF_SERVICE so Nginx removes this replica from load balancing
            mockMvc.perform(get("/actuator/health/readiness"))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.status").value("OUT_OF_SERVICE"));

            // Liveness MUST stay 200 UP so Docker does not needlessly kill a draining replica
            mockMvc.perform(get("/actuator/health/liveness"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("UP"));
        } finally {
            AvailabilityChangeEvent.publish(applicationContext, ReadinessState.ACCEPTING_TRAFFIC);
        }

        // Verify recovery back to 200 UP
        mockMvc.perform(get("/actuator/health/readiness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));

        // Verify custom Prometheus/Micrometer gauges from PlatformOperationalMetricsBinder (OPS-008, OPS-013)
        assertThat(meterRegistry.find("taleb.exam.attempts.active").gauge()).isNotNull();
        assertThat(meterRegistry.find("taleb.exam.attempts.pending_manual").gauge()).isNotNull();
        assertThat(meterRegistry.find("taleb.exam.autosubmit.overdue").gauge()).isNotNull();
        assertThat(meterRegistry.find("taleb.security.otp.circuit_breaker").gauge()).isNotNull();

        // Verify /actuator/prometheus is strictly blocked for anonymous callers (401)
        mockMvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isUnauthorized());
    }

    // ==================== Helpers ====================

    private String login(String phone) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(phone, PASSWORD))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/accessToken/accessToken").asText();
    }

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

    private UUID createQuestion(String teacherToken, String prompt) throws Exception {
        CreateQuestionRequest req = new CreateQuestionRequest(
                QuestionType.MCQ_SINGLE, prompt, null, new BigDecimal("5.00"), "شرح",
                ExplanationPolicy.AFTER_SUBMISSION, "فيزياء", "فيزياء", QuestionDifficulty.MEDIUM, List.of("عام"),
                List.of(
                        new QuestionOptionRequest("3x10^8 m/s", true, 0),
                        new QuestionOptionRequest("3x10^6 m/s", false, 1)));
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
                courseId, null, "امتحان المرونة", "تعليمات", startsAt, endsAt, durationMin, 2, ExamResultPolicy.IMMEDIATE, false, BigDecimal.ZERO);
        MvcResult res = mockMvc.perform(post("/api/v1/teacher/assessments/exams")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated()).andReturn();
        UUID examId = UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/id").asText());

        mockMvc.perform(post("/api/v1/teacher/assessments/" + examId + "/questions/batch")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new BatchAddExamQuestionsRequest(
                                List.of(new AddExamQuestionRequest(qIds.get(0), new BigDecimal("5.00"), 0))))))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/v1/teacher/assessments/" + examId + "/publish")
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isOk());
        return examId;
    }
}
