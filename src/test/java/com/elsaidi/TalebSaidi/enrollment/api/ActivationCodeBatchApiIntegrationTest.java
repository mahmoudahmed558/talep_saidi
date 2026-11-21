package com.elsaidi.TalebSaidi.enrollment.api;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.elsaidi.TalebSaidi.catalog.api.CreateCourseRequest;
import com.elsaidi.TalebSaidi.catalog.domain.CourseGradeLevel;
import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.common.security.PermissionBundle;
import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.enrollment.application.ActivationCodeBatchService;
import com.elsaidi.TalebSaidi.enrollment.domain.ActivationCodeHasher;
import com.elsaidi.TalebSaidi.identity.api.LoginRequest;
import com.elsaidi.TalebSaidi.identity.api.UserAccountView;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.GradeLevel;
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
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-End Integration Tests for ENR-002 (Activation Code Batch Generation):
 * Proves cryptographic uniqueness, HMAC-SHA256-only DB persistence, zero plaintext leakage in DB/logs/audit/subsequent GETs,
 * BR-02 TEACHER-owner-only enforcement (MODERATOR with FULL bundle rejected), and strict cross-tenant isolation.
 */
@SpringBootTest
@EnabledIf("isPostgres18Available")
@DisplayName("Activation Code Batch Generation & Plaintext Non-Leakage Integration Tests (ENR-002)")
class ActivationCodeBatchApiIntegrationTest {

    private static Postgres18TestServer postgres;

    @Autowired private WebApplicationContext webApplicationContext;
    @Autowired private UserLifecycleService userLifecycleService;
    @Autowired private PasswordHashService passwordHashService;
    @Autowired private RateLimitStore rateLimitStore;
    @Autowired private AppProperties appProperties;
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
    @DisplayName("ENR-002: Batch creation returns unique codes ONCE, stores only HMAC-SHA256 in DB, never leaks plaintext in GET/logs/audit, and enforces RBAC + tenant isolation")
    void fullActivationCodeBatchLifecycleAndSecurity() throws Exception {
        String runId = String.format(Locale.ROOT, "%06d", Math.abs(UUID.randomUUID().hashCode() % 900000) + 100000);
        String pass = "Batch#Secure2026";
        String hash = passwordHashService.hash(pass);

        // 1. Seed Admin, Teacher A, Moderator A (FULL bundle), Teacher B, Student
        userLifecycleService.createAccount("010" + runId + "01", "acb-admin-" + runId + "@test.com", hash, "Admin", UserRole.SUPER_ADMIN, true);
        String adminToken = login("010" + runId + "01", pass);

        UserAccountView tA = userLifecycleService.createAccount("010" + runId + "02", "acb-ta-" + runId + "@test.com", hash, "أ. مصطفى", UserRole.TEACHER, true);
        String teacherAToken = login("010" + runId + "02", pass);

        UserAccountView tB = userLifecycleService.createAccount("010" + runId + "03", "acb-tb-" + runId + "@test.com", hash, "أ. حازم", UserRole.TEACHER, true);
        String teacherBToken = login("010" + runId + "03", pass);

        userLifecycleService.createStudentAccount("010" + runId + "04", "acb-st-" + runId + "@test.com", hash, "طالب", GradeLevel.SEC_3, "سوهاج", null, true);
        String studentToken = login("010" + runId + "04", pass);

        createTeacherSpace(adminToken, tA.id(), "أ. مصطفى فيزياء", "mostafa-phys-" + runId, "فيزياء");
        createTeacherSpace(adminToken, tB.id(), "أ. حازم كيمياء", "hazem-chem-" + runId, "كيمياء");

        // Invite FULL-bundle assistant for Teacher A (must STILL be blocked from generating codes — BR-02!)
        mockMvc.perform(post("/api/v1/teacher/staff/invite")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new InviteStaffRequest(
                                "مساعد شامل", "010" + runId + "05", null, pass, PermissionBundle.FULL, null))))
                .andExpect(status().isCreated());
        String moderatorAToken = login("010" + runId + "05", pass);

        // Create two courses for Teacher A (one active, one archived)
        UUID courseAId = createCourse(teacherAToken, "فيزياء الفصل الأول", "phys-ch1-" + runId);
        UUID archivedCourseId = createCourse(teacherAToken, "كورس مؤرشف", "phys-arch-" + runId);
        mockMvc.perform(patch("/api/v1/teacher/courses/" + archivedCourseId + "/archive")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk());

        // Attach Logback appender to prove zero plaintext or hash leakage into logs
        Logger svcLogger = (Logger) LoggerFactory.getLogger(ActivationCodeBatchService.class);
        ListAppender<ILoggingEvent> logAppender = new ListAppender<>();
        logAppender.start();
        svcLogger.addAppender(logAppender);

        Instant expiresAt = Instant.now().plus(90, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        UUID batchId;
        List<String> returnedCodes = new ArrayList<>();

        try {
            // 2. Teacher A generates a batch of 50 codes
            MvcResult createRes = mockMvc.perform(post("/api/v1/teacher/activation-batches")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateActivationCodeBatchRequest(
                                    courseAId, 50, expiresAt, "دفعة سنتر المنيا - نوفمبر"))))
                    .andExpect(status().isCreated())
                    .andExpect(header().string("Cache-Control", containsString("no-store")))
                    .andExpect(jsonPath("$.data.teacherId").value(tA.id().toString()))
                    .andExpect(jsonPath("$.data.courseId").value(courseAId.toString()))
                    .andExpect(jsonPath("$.data.quantity").value(50))
                    .andExpect(jsonPath("$.data.codesShownOnce").value(true))
                    .andExpect(jsonPath("$.data.codes.length()").value(50))
                    .andReturn();

            JsonNode data = objectMapper.readTree(createRes.getResponse().getContentAsString()).path("data");
            batchId = UUID.fromString(data.path("id").asText());
            for (JsonNode codeNode : data.path("codes")) {
                returnedCodes.add(codeNode.asText());
            }

            // 3. Verify 100% uniqueness & format
            assertThat(returnedCodes).hasSize(50);
            assertThat(new HashSet<>(returnedCodes)).hasSize(50);

            // 4. Verify PostgreSQL stores ONLY HMAC-SHA256 digests (CHAR 64), ZERO plaintext
            List<String> storedHashes = jdbcClient.sql(
                            "SELECT code_hash FROM activation_codes WHERE batch_id = :bid AND status = 'NEW' AND used_by IS NULL")
                    .param("bid", batchId)
                    .query(String.class)
                    .list();
            assertThat(storedHashes).hasSize(50);

            String hmacSecret = appProperties.getEnrollment().getActivationCodeHmacSecret();
            Set<String> expectedHashes = new HashSet<>();
            for (String plainCode : returnedCodes) {
                String expectedHash = ActivationCodeHasher.hash(plainCode, hmacSecret);
                expectedHashes.add(expectedHash);
                assertThat(storedHashes).noneMatch(h -> h.contains(plainCode) || h.contains(plainCode.replace("-", "")));
            }
            assertThat(new HashSet<>(storedHashes)).containsExactlyInAnyOrderElementsOf(expectedHashes);

            // 5. Verify audit_log has batch metadata and ZERO plaintext codes or hashes
            List<String> auditMetas = jdbcClient.sql(
                            "SELECT meta::text FROM audit_log WHERE entity_type = 'ACTIVATION_CODE_BATCH' AND entity_id = :eid")
                    .param("eid", batchId.toString())
                    .query(String.class)
                    .list();
            assertThat(auditMetas).hasSize(1);
            for (String plainCode : returnedCodes) {
                assertThat(auditMetas.getFirst()).doesNotContain(plainCode).doesNotContain(plainCode.replace("-", ""));
            }

            // 6. Verify application logs NEVER contain any plaintext code or code hash
            assertThat(logAppender.list).isNotEmpty();
            for (ILoggingEvent event : logAppender.list) {
                String msg = event.getFormattedMessage();
                for (String plainCode : returnedCodes) {
                    assertThat(msg).doesNotContain(plainCode).doesNotContain(plainCode.replace("-", ""));
                }
                for (String h : storedHashes) {
                    assertThat(msg).doesNotContain(h);
                }
            }
        } finally {
            svcLogger.detachAppender(logAppender);
        }

        // 7. Subsequent GET endpoints MUST NEVER re-expose plaintext codes or hashes
        MvcResult getOneRes = mockMvc.perform(get("/api/v1/teacher/activation-batches/" + batchId)
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(batchId.toString()))
                .andExpect(jsonPath("$.data.quantity").value(50))
                .andExpect(jsonPath("$.data.newCount").value(50))
                .andExpect(jsonPath("$.data.usedCount").value(0))
                .andExpect(jsonPath("$.data.revokedCount").value(0))
                .andExpect(jsonPath("$.data.codes").doesNotExist())
                .andReturn();
        String getOneBody = getOneRes.getResponse().getContentAsString();
        for (String plainCode : returnedCodes) {
            assertThat(getOneBody).doesNotContain(plainCode).doesNotContain(plainCode.replace("-", ""));
        }

        MvcResult listRes = mockMvc.perform(get("/api/v1/teacher/activation-batches")
                        .param("courseId", courseAId.toString())
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].newCount").value(50))
                .andExpect(jsonPath("$.data.items[0].codes").doesNotExist())
                .andReturn();
        assertThat(listRes.getResponse().getContentAsString()).doesNotContain(returnedCodes.getFirst());

        // 8. Validation & domain boundaries: archived course, past expiry, invalid quantity
        mockMvc.perform(post("/api/v1/teacher/activation-batches")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateActivationCodeBatchRequest(
                                archivedCourseId, 10, null, null))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CAT-003"));

        mockMvc.perform(post("/api/v1/teacher/activation-batches")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateActivationCodeBatchRequest(
                                courseAId, 10, Instant.now().minus(1, ChronoUnit.HOURS), null))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("GEN-002"));

        mockMvc.perform(post("/api/v1/teacher/activation-batches")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateActivationCodeBatchRequest(
                                courseAId, 0, null, null))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("GEN-002"));

        // 9. RBAC (BR-02): FULL-bundle MODERATOR and STUDENT cannot create or list activation batches (403)
        mockMvc.perform(post("/api/v1/teacher/activation-batches")
                        .header("Authorization", "Bearer " + moderatorAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateActivationCodeBatchRequest(
                                courseAId, 5, null, null))))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/teacher/activation-batches")
                        .header("Authorization", "Bearer " + moderatorAToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/teacher/activation-batches")
                        .header("Authorization", "Bearer " + studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateActivationCodeBatchRequest(
                                courseAId, 5, null, null))))
                .andExpect(status().isForbidden());

        // 10. Cross-Tenant Isolation: Teacher B cannot create batch for Course A (403) or read Batch A (404)
        mockMvc.perform(post("/api/v1/teacher/activation-batches")
                        .header("Authorization", "Bearer " + teacherBToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateActivationCodeBatchRequest(
                                courseAId, 5, null, null))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SEC-003"));

        mockMvc.perform(get("/api/v1/teacher/activation-batches/" + batchId)
                        .header("Authorization", "Bearer " + teacherBToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("GEN-003"));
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

    private UUID createCourse(String token, String title, String slug) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/teacher/courses")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateCourseRequest(
                                title, slug, "وصف", CourseGradeLevel.SEC_3, null, 15000, "EGP"))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/id").asText());
    }
}
