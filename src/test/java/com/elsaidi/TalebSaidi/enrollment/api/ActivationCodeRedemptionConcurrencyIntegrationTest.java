package com.elsaidi.TalebSaidi.enrollment.api;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.elsaidi.TalebSaidi.catalog.api.CreateCourseRequest;
import com.elsaidi.TalebSaidi.catalog.domain.CourseGradeLevel;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.enrollment.application.ActivationCodeRedemptionService;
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
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Integration & Concurrency Tests for ENR-003 (Atomic Single-Use Activation Code Redemption, BR-05, DB-010):
 * - 10-thread real PostgreSQL concurrency race on the same code: exactly 1 succeeds, 9 fail with BIZ-002.
 * - Same-student idempotent replay succeeds (idempotentReplay=true) without duplicate enrollment.
 * - Rollback safety: failed redemption (already actively enrolled / draft course) leaves code NEW (not burned).
 * - Expiry, revocation, invalid code, RBAC, and zero plaintext logging.
 */
@SpringBootTest
@EnabledIf("isPostgres18Available")
@DisplayName("Atomic Activation Code Redemption & 10-Thread Concurrency Tests (ENR-003)")
class ActivationCodeRedemptionConcurrencyIntegrationTest {

    private static Postgres18TestServer postgres;

    @Autowired private WebApplicationContext webApplicationContext;
    @Autowired private UserLifecycleService userLifecycleService;
    @Autowired private PasswordHashService passwordHashService;
    @Autowired private RateLimitStore rateLimitStore;
    @Autowired private ActivationCodeRedemptionService redemptionService;
    @Autowired private JdbcClient jdbcClient;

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
    static void configureProperties(DynamicPropertyRegistry registry) {
        if (postgres != null) {
            registry.add("spring.datasource.url", postgres::getJdbcUrl);
            registry.add("spring.datasource.username", postgres::getUsername);
            registry.add("spring.datasource.password", postgres::getPassword);
        }
    }

    @BeforeEach
    void setUp() {
        rateLimitStore.resetLocalCounters();
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    @Test
    @DisplayName("ENR-003 Concurrency Proof: 10 concurrent students redeeming the SAME code -> EXACTLY 1 wins, 9 fail safely with BIZ-002")
    void tenConcurrentStudentsRedeemingSameCode_exactlyOneWins() throws Exception {
        String runId = String.format(Locale.ROOT, "%06d", Math.abs(UUID.randomUUID().hashCode() % 900000) + 100000);
        String pass = "Race#Pass2026";
        String hash = passwordHashService.hash(pass);

        userLifecycleService.createAccount("010" + runId + "01", "rc-adm-" + runId + "@test.com", hash, "Admin", UserRole.SUPER_ADMIN, true);
        String adminToken = login("010" + runId + "01", pass);

        UserAccountView teacher = userLifecycleService.createAccount("010" + runId + "02", "rc-t-" + runId + "@test.com", hash, "أ. سيف", UserRole.TEACHER, true);
        String teacherToken = login("010" + runId + "02", pass);
        createTeacherSpace(adminToken, teacher.id(), "أ. سيف رياضيات", "seif-math-" + runId, "رياضيات");

        UUID courseId = createAndPublishCourse(teacherToken, "تفاضل وتكامل", "calc-" + runId);
        List<String> codes = generateBatchCodes(teacherToken, courseId, 1, Instant.now().plus(30, ChronoUnit.DAYS));
        String contestedCode = codes.getFirst();

        // Create 10 distinct students
        int threads = 10;
        List<UUID> studentIds = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            String suffix = String.format(Locale.ROOT, "%02d", 10 + i);
            UserAccountView st = userLifecycleService.createStudentAccount(
                    "011" + runId + suffix, "rc-s" + i + "-" + runId + "@test.com", hash,
                    "طالب " + i, GradeLevel.SEC_3, "أسيوط", null, true);
            studentIds.add(st.id());
        }

        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);

        AtomicInteger successes = new AtomicInteger(0);
        AtomicInteger alreadyUsedRejects = new AtomicInteger(0);
        List<Throwable> unexpectedErrors = Collections.synchronizedList(new ArrayList<>());
        List<UUID> winners = Collections.synchronizedList(new ArrayList<>());

        for (UUID studentId : studentIds) {
            pool.submit(() -> {
                ready.countDown();
                try {
                    start.await(5, TimeUnit.SECONDS);
                    RedeemActivationCodeResponse resp = redemptionService.redeem(
                            studentId, new RedeemActivationCodeRequest(contestedCode));
                    assertThat(resp.idempotentReplay()).isFalse();
                    winners.add(studentId);
                    successes.incrementAndGet();
                } catch (BusinessException ex) {
                    if (ex.getErrorCode() == ErrorCode.ACTIVATION_CODE_ALREADY_USED) {
                        alreadyUsedRejects.incrementAndGet();
                    } else {
                        unexpectedErrors.add(ex);
                    }
                } catch (Throwable t) {
                    unexpectedErrors.add(t);
                } finally {
                    done.countDown();
                }
            });
        }

        assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
        start.countDown();
        assertThat(done.await(30, TimeUnit.SECONDS)).isTrue();
        pool.shutdownNow();

        assertThat(unexpectedErrors).isEmpty();
        assertThat(successes.get()).isEqualTo(1);
        assertThat(alreadyUsedRejects.get()).isEqualTo(9);
        assertThat(winners).hasSize(1);

        // Verify exact PostgreSQL state: 1 enrollment row, 1 USED code pointing to winner
        Integer enrollmentCount = jdbcClient.sql("SELECT COUNT(*) FROM enrollments WHERE course_id = :cid")
                .param("cid", courseId)
                .query(Integer.class)
                .single();
        assertThat(enrollmentCount).isEqualTo(1);

        UUID recordedRedeemer = jdbcClient.sql("""
                        SELECT c.used_by FROM activation_codes c
                        JOIN activation_code_batches b ON b.id = c.batch_id
                        WHERE b.course_id = :cid AND c.status = 'USED'
                        """)
                .param("cid", courseId)
                .query(UUID.class)
                .single();
        assertThat(recordedRedeemer).isEqualTo(winners.getFirst());
    }

    @Test
    @DisplayName("ENR-003 API Flow: redemption, idempotent replay, rollback safety (no burned code), expiry, revocation, RBAC, and zero log leaks")
    void apiRedemptionIdempotencyRollbackAndSecurity() throws Exception {
        String runId = String.format(Locale.ROOT, "%06d", Math.abs(UUID.randomUUID().hashCode() % 900000) + 100000);
        String pass = "Redeem#Pass2026";
        String hash = passwordHashService.hash(pass);

        userLifecycleService.createAccount("012" + runId + "01", "rd-adm-" + runId + "@test.com", hash, "Admin", UserRole.SUPER_ADMIN, true);
        String adminToken = login("012" + runId + "01", pass);

        UserAccountView teacher = userLifecycleService.createAccount("012" + runId + "02", "rd-t-" + runId + "@test.com", hash, "أ. وليد", UserRole.TEACHER, true);
        String teacherToken = login("012" + runId + "02", pass);
        createTeacherSpace(adminToken, teacher.id(), "أ. وليد كيمياء", "walid-chem-" + runId, "كيمياء");

        UserAccountView s1 = userLifecycleService.createStudentAccount("012" + runId + "03", "rd-s1-" + runId + "@test.com", hash, "طالب أول", GradeLevel.SEC_3, "قنا", null, true);
        String student1Token = login("012" + runId + "03", pass);

        UserAccountView s2 = userLifecycleService.createStudentAccount("012" + runId + "04", "rd-s2-" + runId + "@test.com", hash, "طالب ثاني", GradeLevel.SEC_3, "سوهاج", null, true);
        String student2Token = login("012" + runId + "04", pass);

        UUID publishedCourseId = createAndPublishCourse(teacherToken, "كيمياء عضوية", "org-chem-" + runId);
        UUID draftCourseId = createDraftCourse(teacherToken, "كورس مسودة", "draft-chem-" + runId);

        List<String> codes = generateBatchCodes(teacherToken, publishedCourseId, 4, Instant.now().plus(60, ChronoUnit.DAYS));
        String code1 = codes.get(0);
        String code2 = codes.get(1);
        String codeToRevoke = codes.get(2);
        String codeToExpire = codes.get(3);

        List<String> draftCodes = generateBatchCodes(teacherToken, draftCourseId, 1, Instant.now().plus(60, ChronoUnit.DAYS));

        // Attach Logback appender to assert ZERO plaintext code leakage
        Logger redemptionLogger = (Logger) LoggerFactory.getLogger(ActivationCodeRedemptionService.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        redemptionLogger.addAppender(appender);

        try {
            // 1. Student 1 redeems code1 (lowercase + spaces normalization test)
            MvcResult redeemRes = mockMvc.perform(post("/api/v1/student/activation-codes/redeem")
                            .header("Authorization", "Bearer " + student1Token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new RedeemActivationCodeRequest("  " + code1.toLowerCase(Locale.ROOT) + "  "))))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control", containsString("no-store")))
                    .andExpect(jsonPath("$.data.courseId").value(publishedCourseId.toString()))
                    .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                    .andExpect(jsonPath("$.data.idempotentReplay").value(false))
                    .andReturn();
            String enrollmentId = objectMapper.readTree(redeemRes.getResponse().getContentAsString()).at("/data/enrollmentId").asText();

            // 2. Same student replays code1 -> idempotent 200 OK with idempotentReplay=true & same enrollmentId
            mockMvc.perform(post("/api/v1/student/activation-codes/redeem")
                            .header("Authorization", "Bearer " + student1Token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new RedeemActivationCodeRequest(code1))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.enrollmentId").value(enrollmentId))
                    .andExpect(jsonPath("$.data.idempotentReplay").value(true));

            // 3. Student 2 trying to redeem code1 -> 409 BIZ-002 ACTIVATION_CODE_ALREADY_USED
            mockMvc.perform(post("/api/v1/student/activation-codes/redeem")
                            .header("Authorization", "Bearer " + student2Token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new RedeemActivationCodeRequest(code1))))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("BIZ-002"));

            // 4. Rollback safety: Student 1 (already actively enrolled) tries fresh code2 -> 409 BIZ-001 AND code2 stays NEW!
            mockMvc.perform(post("/api/v1/student/activation-codes/redeem")
                            .header("Authorization", "Bearer " + student1Token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new RedeemActivationCodeRequest(code2))))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("BIZ-001"));

            // Prove code2 was NOT burned by having Student 2 redeem it cleanly!
            mockMvc.perform(post("/api/v1/student/activation-codes/redeem")
                            .header("Authorization", "Bearer " + student2Token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new RedeemActivationCodeRequest(code2))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.courseId").value(publishedCourseId.toString()))
                    .andExpect(jsonPath("$.data.idempotentReplay").value(false));

            // 5. Draft course code fails 400 BIZ-003 AND rolls back to NEW
            mockMvc.perform(post("/api/v1/student/activation-codes/redeem")
                            .header("Authorization", "Bearer " + student1Token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new RedeemActivationCodeRequest(draftCodes.getFirst()))))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("BIZ-003"));

            Integer draftCodeNewCount = jdbcClient.sql("""
                            SELECT COUNT(*) FROM activation_codes c
                            JOIN activation_code_batches b ON b.id = c.batch_id
                            WHERE b.course_id = :cid AND c.status = 'NEW'
                            """)
                    .param("cid", draftCourseId)
                    .query(Integer.class)
                    .single();
            assertThat(draftCodeNewCount).isEqualTo(1);

            // 6. Revoked code fails 400 BIZ-003
            jdbcClient.sql("""
                            UPDATE activation_codes SET status = 'REVOKED'
                            WHERE id = (
                                SELECT c.id FROM activation_codes c
                                JOIN activation_code_batches b ON b.id = c.batch_id
                                WHERE b.course_id = :cid AND c.status = 'NEW'
                                ORDER BY c.id ASC LIMIT 1
                            )
                            """)
                    .param("cid", publishedCourseId)
                    .update();
            // Remaining two NEW codes were codeToRevoke & codeToExpire; make sure expired batch also fails
            jdbcClient.sql("UPDATE activation_code_batches SET expires_at = now() - interval '1 hour' WHERE course_id = :cid")
                    .param("cid", publishedCourseId)
                    .update();

            mockMvc.perform(post("/api/v1/student/activation-codes/redeem")
                            .header("Authorization", "Bearer " + student1Token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new RedeemActivationCodeRequest(codeToRevoke))))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("BIZ-003"));

            mockMvc.perform(post("/api/v1/student/activation-codes/redeem")
                            .header("Authorization", "Bearer " + student1Token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new RedeemActivationCodeRequest(codeToExpire))))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("BIZ-003"));

            // 7. Unknown code fails 400 BIZ-003; Teacher cannot redeem student codes (403)
            mockMvc.perform(post("/api/v1/student/activation-codes/redeem")
                            .header("Authorization", "Bearer " + student1Token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new RedeemActivationCodeRequest("2345-6789-ABCD-EFGH"))))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("BIZ-003"));

            mockMvc.perform(post("/api/v1/student/activation-codes/redeem")
                            .header("Authorization", "Bearer " + teacherToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new RedeemActivationCodeRequest(code1))))
                    .andExpect(status().isForbidden());

            // 8. Verify ZERO plaintext codes appear in logs or audit_log
            for (ILoggingEvent event : appender.list) {
                assertThat(event.getFormattedMessage())
                        .doesNotContain(code1)
                        .doesNotContain(code2);
            }
            List<String> audits = jdbcClient.sql("SELECT meta::text FROM audit_log WHERE action = 'ACTIVATION_CODE_REDEEMED'")
                    .query(String.class)
                    .list();
            assertThat(audits).isNotEmpty();
            for (String meta : audits) {
                assertThat(meta).doesNotContain(code1).doesNotContain(code2);
            }
        } finally {
            redemptionLogger.detachAppender(appender);
        }
    }

    private String login(String phone, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(phone, password))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString())
                .at("/data/accessToken/accessToken").asText();
    }

    private void createTeacherSpace(String adminToken, UUID teacherId, String displayName, String slug, String subject) throws Exception {
        mockMvc.perform(post("/api/v1/admin/teachers")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                teacherId, displayName, slug, subject, "نبذة", 5000, 10))))
                .andExpect(status().isCreated());
    }

    private UUID createDraftCourse(String token, String title, String slug) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/teacher/courses")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateCourseRequest(
                                title, slug, "وصف", CourseGradeLevel.SEC_3, null, 15000, "EGP"))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/id").asText());
    }

    private UUID createAndPublishCourse(String token, String title, String slug) throws Exception {
        UUID courseId = createDraftCourse(token, title, slug);
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/submit")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/approve")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/publish")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
        return courseId;
    }

    private List<String> generateBatchCodes(String token, UUID courseId, int quantity, Instant expiresAt) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/teacher/activation-batches")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateActivationCodeBatchRequest(
                                courseId, quantity, expiresAt, "دفعة اختبار"))))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode codesNode = objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/codes");
        List<String> list = new ArrayList<>();
        for (JsonNode n : codesNode) {
            list.add(n.asText());
        }
        return list;
    }
}
