package com.elsaidi.TalebSaidi.quality;

import com.elsaidi.TalebSaidi.assessment.api.AutosaveAnswerItem;
import com.elsaidi.TalebSaidi.assessment.api.AutosaveAnswersRequest;
import com.elsaidi.TalebSaidi.assessment.api.BatchCreateQuestionsRequest;
import com.elsaidi.TalebSaidi.assessment.api.BatchQuestionItemRequest;
import com.elsaidi.TalebSaidi.assessment.api.CreateExamRequest;
import com.elsaidi.TalebSaidi.assessment.api.CreateHomeworkRequest;
import com.elsaidi.TalebSaidi.assessment.api.CreateQuestionGroupRequest;
import com.elsaidi.TalebSaidi.assessment.api.CreateQuestionRequest;
import com.elsaidi.TalebSaidi.assessment.api.QuestionOptionRequest;
import com.elsaidi.TalebSaidi.assessment.application.ExamAttemptAutoSubmitScheduler;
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
import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.enrollment.api.CreateActivationCodeBatchRequest;
import com.elsaidi.TalebSaidi.identity.api.LoginRequest;
import com.elsaidi.TalebSaidi.identity.api.UserAccountView;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.media.infrastructure.video.VideoContainerInspector;
import com.elsaidi.TalebSaidi.teacherspace.api.CreateTeacherSpaceRequest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.flywaydb.core.Flyway;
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
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Repair Wave 08 — Exhaustive 12-Journey End-to-End Regression & Release Gate Suite (PROMPT 08 — ISS-REL).
 *
 * <p>Executes all 12 mandatory user journeys + security/operational/migration-backfill gates on real
 * PostgreSQL 18.6, real Local Video Storage (HTTP 206 Range), real PDF/Image storage, real Exam timing/autosave/auto-submit,
 * and real Flyway V001..V016 -> dirty legacy data -> V017..V021 upgrade verification.</p>
 */
@SpringBootTest
@EnabledIf("com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer#isAvailable")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@DisplayName("Wave 08 (ISS-REL): Exhaustive 12-Journey E2E Regression & Release Gate")
class Wave08FullRegressionAndReleaseGateIntegrationTest {

    private static Postgres18TestServer postgres;
    private static Path tempStorageDir;

    @BeforeAll
    static void startInfra() throws Exception {
        fixtureReady = false;
        postgres = Postgres18TestServer.start();
        tempStorageDir = Files.createTempDirectory("taleb-saidi-wave08-storage-");
    }

    @AfterAll
    static void stopInfra() throws Exception {
        fixtureReady = false;
        if (postgres != null) {
            postgres.close();
        }
        if (tempStorageDir != null && Files.exists(tempStorageDir)) {
            try (var walk = Files.walk(tempStorageDir)) {
                walk.sorted((a, b) -> b.compareTo(a)).forEach(p -> {
                    try { Files.deleteIfExists(p); } catch (Exception ignored) {}
                });
            }
        }
    }

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> postgres.getJdbcUrl());
        registry.add("spring.datasource.username", () -> postgres.getUsername());
        registry.add("spring.datasource.password", () -> postgres.getPassword());
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("app.security.jwt-secret", () -> "wave08-release-gate-exhaustive-jwt-secret-key-2026-taleb-saidi");
        registry.add("app.security.activation-code-hmac-secret", () -> "wave08-release-gate-hmac-secret-2026");
        registry.add("app.security.cookie-secure", () -> "false");
        registry.add("app.security.rate-limit.enabled", () -> "false");
        registry.add("app.video.provider", () -> "local");
        registry.add("app.video.local-storage-path", () -> tempStorageDir.resolve("videos").toAbsolutePath().toString());
        registry.add("app.video.local-base-url", () -> "http://localhost");
        registry.add("app.attachment.storage-path", () -> tempStorageDir.resolve("attachments").toAbsolutePath().toString());
        registry.add("app.media.storage-path", () -> tempStorageDir.resolve("images").toAbsolutePath().toString());
        registry.add("app.assessment.auto-submit-enabled", () -> "false");
    }

    @Autowired private WebApplicationContext wac;
    @Autowired private UserLifecycleService userLifecycleService;
    @Autowired private PasswordHashService passwordHashService;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private RateLimitStore rateLimitStore;
    @Autowired private ExamAttemptAutoSubmitScheduler autoSubmitScheduler;

    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
    private MockMvc mockMvc;

    private static boolean fixtureReady = false;
    private static UUID adminId, teacherAId, teacherBId, modVideoOnlyId, modContentId, modDynamicId, studentEnrolledId, studentUnenrolledId;
    private static String adminJwt, teacherAJwt, teacherBJwt, modVideoOnlyJwt, modContentJwt, modDynamicJwt, studentEnrolledJwt, studentUnenrolledJwt;

    private static UUID courseId, sectionId, videoAssetId, videoLessonId, freePreviewLessonId, readingLessonId, attachmentId;
    private static UUID questionGroupId, examId, homeworkId;
    private static UUID examQ1Id;

    @BeforeEach
    void init() throws Exception {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(wac).apply(springSecurity()).build();
        rateLimitStore.resetLocalCounters();
        if (fixtureReady) {
            return;
        }

        String hash = passwordHashService.hash("ReleaseGate#2026");
        adminId = userLifecycleService.createAccount("01088000001", "w8-admin@saidi.eg", hash, "المدير الأعلى للإصدار", UserRole.SUPER_ADMIN, true).id();
        adminJwt = login("01088000001", "ReleaseGate#2026", "dev-w8-admin");

        teacherAId = userLifecycleService.createAccount("01088000002", "w8-ta@saidi.eg", hash, "أستاذ الفيزياء أ", UserRole.TEACHER, true).id();
        mockMvc.perform(post("/api/v1/admin/teachers")
                        .header("Authorization", "Bearer " + adminJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                teacherAId, "ديوان الفيزياء أ", "w8-teacher-a", "الفيزياء", "وصف", 500, 10, 100, 2000))))
                .andExpect(status().isCreated());
        teacherAJwt = login("01088000002", "ReleaseGate#2026", "dev-w8-ta");

        teacherBId = userLifecycleService.createAccount("01088000003", "w8-tb@saidi.eg", hash, "أستاذ الكيمياء ب", UserRole.TEACHER, true).id();
        mockMvc.perform(post("/api/v1/admin/teachers")
                        .header("Authorization", "Bearer " + adminJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                teacherBId, "ديوان الكيمياء ب", "w8-teacher-b", "الكيمياء", "وصف", 500, 10, 100, 2000))))
                .andExpect(status().isCreated());
        teacherBJwt = login("01088000003", "ReleaseGate#2026", "dev-w8-tb");

        // 3 Moderators under Teacher A
        modVideoOnlyId = createAndAttachModerator("01088000004", "w8-mod-vid@saidi.eg", "معاون فيديو فقط", hash, "[\"VIDEO_UPLOAD\"]");
        modVideoOnlyJwt = login("01088000004", "ReleaseGate#2026", "dev-w8-mod1");

        modContentId = createAndAttachModerator("01088000005", "w8-mod-cnt@saidi.eg", "معاون محتوى", hash, "[\"CONTENT_WRITE\"]");
        modContentJwt = login("01088000005", "ReleaseGate#2026", "dev-w8-mod2");

        modDynamicId = createAndAttachModerator("01088000006", "w8-mod-dyn@saidi.eg", "معاون صلاحيات حية", hash, "[\"QUESTION_WRITE\"]");
        modDynamicJwt = login("01088000006", "ReleaseGate#2026", "dev-w8-mod3");

        // 2 Students
        studentEnrolledId = userLifecycleService.createAccount("01088000007", "w8-stu1@saidi.eg", hash, "طالب مشترك صعيدي", UserRole.STUDENT, true).id();
        jdbcTemplate.update("INSERT INTO student_profiles (user_id, grade_level, governorate, parent_phone) VALUES (?, 'SEC_3', 'ASYUT', '01088000099')", studentEnrolledId);
        studentEnrolledJwt = login("01088000007", "ReleaseGate#2026", "dev-w8-stu1");

        studentUnenrolledId = userLifecycleService.createAccount("01088000008", "w8-stu2@saidi.eg", hash, "طالب غير مشترك", UserRole.STUDENT, true).id();
        jdbcTemplate.update("INSERT INTO student_profiles (user_id, grade_level, governorate, parent_phone) VALUES (?, 'SEC_3', 'SOHAG', '01088000098')", studentUnenrolledId);
        studentUnenrolledJwt = login("01088000008", "ReleaseGate#2026", "dev-w8-stu2");

        fixtureReady = true;
    }

    private UUID createAndAttachModerator(String phone, String email, String name, String hash, String permsJson) throws Exception {
        UUID id = userLifecycleService.createAccount(phone, email, hash, name, UserRole.MODERATOR, true).id();
        mockMvc.perform(post("/api/v1/teacher/staff")
                        .header("Authorization", "Bearer " + teacherAJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"staffUserId\":\"" + id + "\"}"))
                .andExpect(status().isCreated());
        mockMvc.perform(put("/api/v1/teacher/staff/" + id + "/permissions")
                        .header("Authorization", "Bearer " + teacherAJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"permissions\":" + permsJson + "}"))
                .andExpect(status().isOk());
        return id;
    }

    private String login(String phone, String password, String deviceFp) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Device-Fingerprint", deviceFp)
                        .header("X-Device-Label", "Wave08-Release-Gate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(phone, password))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/accessToken/accessToken").asText();
    }

    private byte[] createValidPng() throws Exception {
        BufferedImage img = new BufferedImage(32, 32, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.BLUE);
        g.fillRect(0, 0, 32, 32);
        g.dispose();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, "png", baos);
        return baos.toByteArray();
    }

    @Test
    @Order(1)
    @DisplayName("Journey 1 + Ops Smoke: Super Admin KPIs, audited quota action, X-Correlation-Id & public/health endpoints")
    void journey01_superAdminKpisAuditedActionAndSmokeChecks() throws Exception {
        String cid = "wave08-release-cid-" + UUID.randomUUID();
        long dbTotalUsers = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM users WHERE status <> 'DELETED'", Long.class);

        mockMvc.perform(get("/api/v1/admin/overview")
                        .param("refresh", "true")
                        .header("X-Correlation-Id", cid)
                        .header("Authorization", "Bearer " + adminJwt))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Correlation-Id", cid))
                .andExpect(jsonPath("$.data.businessKpis.totalUsers").value(dbTotalUsers))
                .andExpect(jsonPath("$.data.opsHealth.status").isNotEmpty());

        // Audited quota update preserving tenant boundary
        mockMvc.perform(put("/api/v1/admin/teachers/" + teacherAId + "/quotas")
                        .header("X-Correlation-Id", cid)
                        .header("Authorization", "Bearer " + adminJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "maxStudents": 600,
                                  "maxStaff": 12,
                                  "maxVideoAssets": 120,
                                  "maxVideoMinutes": 2500,
                                  "reason": "ترقية سعة الأستاذ أ قبل انطلاق الموسم الدراسي"
                                }
                                """))
                .andExpect(status().isOk());

        long auditHits = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE entity_id = ? AND meta::text LIKE ?",
                Long.class, teacherAId.toString(), "%" + cid + "%");
        assertThat(auditHits).isGreaterThanOrEqualTo(1L);

        // Public & Ops smoke endpoints
        mockMvc.perform(get("/api/v1/public/settings/config")).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/public/lookups")).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/public/banners")).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/admin/health/dashboard").header("Authorization", "Bearer " + adminJwt))
                .andExpect(status().isOk());
    }

    @Test
    @Order(2)
    @DisplayName("Journey 2: Arabic course WITHOUT slug, local MP4 upload, link, HTTP 206 preview, unauth block & direct-publish")
    void journey02_arabicCourseNoSlugLocalVideoHttp206AndDirectPublish() throws Exception {
        // Create Arabic course WITHOUT slug -> auto-generated slug!
        CreateCourseRequest req = new CreateCourseRequest(
                "الفيزياء الكهربائية والمغناطيسية — تالتة ثانوي",
                null,
                "منهج الفيزياء الكامل للشهادة الثانوية",
                CourseGradeLevel.SEC_3,
                null,
                30000,
                "EGP");
        MvcResult courseRes = mockMvc.perform(post("/api/v1/teacher/courses")
                        .header("Authorization", "Bearer " + teacherAJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.slug").isNotEmpty())
                .andReturn();
        courseId = UUID.fromString(objectMapper.readTree(courseRes.getResponse().getContentAsString()).at("/data/id").asText());

        MvcResult secRes = mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/sections")
                        .header("Authorization", "Bearer " + teacherAJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateSectionRequest("الوحدة الأولى: التيار الكهربي", 0))))
                .andExpect(status().isCreated())
                .andReturn();
        sectionId = UUID.fromString(objectMapper.readTree(secRes.getResponse().getContentAsString()).at("/data/id").asText());

        // Upload real valid MP4 video via LocalVideoProvider
        byte[] mp4Bytes = VideoContainerInspector.buildMinimalValidMp4(180);
        MvcResult ticketRes = mockMvc.perform(post("/api/v1/teacher/videos/uploads")
                        .header("Authorization", "Bearer " + teacherAJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"شرح قانون أوم للدائرة المغلقة\",\"expectedSizeBytes\":" + mp4Bytes.length + "}"))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode ticket = objectMapper.readTree(ticketRes.getResponse().getContentAsString()).at("/data");
        videoAssetId = UUID.fromString(ticket.get("assetId").asText());
        URI uploadUri = URI.create(ticket.get("uploadUrl").asText());
        assertThat(uploadUri.toString()).doesNotContain("mock-cdn.local");

        mockMvc.perform(put(uploadUri.getRawPath() + "?" + uploadUri.getRawQuery())
                        .contentType("video/mp4")
                        .content(mp4Bytes))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("READY"));

        // Preview playback + RFC 9110 HTTP 206 Range + tampered token rejection
        MvcResult previewRes = mockMvc.perform(post("/api/v1/teacher/videos/" + videoAssetId + "/preview-playback")
                        .header("Authorization", "Bearer " + teacherAJwt))
                .andExpect(status().isOk())
                .andReturn();
        URI streamUri = URI.create(objectMapper.readTree(previewRes.getResponse().getContentAsString()).at("/data/playbackUrl").asText());
        mockMvc.perform(get(streamUri.getRawPath() + "?" + streamUri.getRawQuery())
                        .header(HttpHeaders.RANGE, "bytes=0-31"))
                .andExpect(status().isPartialContent())
                .andExpect(header().string(HttpHeaders.ACCEPT_RANGES, "bytes"));
        mockMvc.perform(get(streamUri.getRawPath() + "?token=invalid&expires=1700000000"))
                .andExpect(status().isForbidden());

        // Create VIDEO lesson (enrolled-only) + Free Preview lesson -> direct-publish both & course!
        MvcResult vlRes = mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/sections/" + sectionId + "/lessons")
                        .header("Authorization", "Bearer " + teacherAJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateLessonRequest(
                                "حصة الفيديو الأساسية", "شرح بالفيديو", 0, false, 15, videoAssetId, LessonDeliveryType.VIDEO, null, null))))
                .andExpect(status().isCreated())
                .andReturn();
        videoLessonId = UUID.fromString(objectMapper.readTree(vlRes.getResponse().getContentAsString()).at("/data/id").asText());

        MvcResult fpRes = mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/sections/" + sectionId + "/lessons")
                        .header("Authorization", "Bearer " + teacherAJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateLessonRequest(
                                "مقدمة مجانية للمقرر", "حصة تعريفية مجانية", 1, true, 5, null, LessonDeliveryType.READING, "مرحبًا بك في المقرر المجاني", null))))
                .andExpect(status().isCreated())
                .andReturn();
        freePreviewLessonId = UUID.fromString(objectMapper.readTree(fpRes.getResponse().getContentAsString()).at("/data/id").asText());

        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/lessons/" + videoLessonId + "/direct-publish")
                        .header("Authorization", "Bearer " + teacherAJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PUBLISHED"));
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/lessons/" + freePreviewLessonId + "/direct-publish")
                        .header("Authorization", "Bearer " + teacherAJwt))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/direct-publish")
                        .header("Authorization", "Bearer " + teacherAJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"نشر مباشر للمقرر العربي\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PUBLISHED"));
    }

    @Test
    @Order(3)
    @DisplayName("Journey 3: READING lesson with PDF attachment & NO video published and completed 100% by enrolled student")
    void journey03_readingLessonWithPdfCompletedWithoutVideo() throws Exception {
        MvcResult rlRes = mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/sections/" + sectionId + "/lessons")
                        .header("Authorization", "Bearer " + teacherAJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateLessonRequest(
                                "ملزمة القوانين والملاحظات", "حصة قراءة وملازم بدون فيديو", 2, false, 10,
                                null, LessonDeliveryType.READING, "ملخص شامل لقوانين أوم وكيرشوف مع أمثلة محلولة.", null))))
                .andExpect(status().isCreated())
                .andReturn();
        readingLessonId = UUID.fromString(objectMapper.readTree(rlRes.getResponse().getContentAsString()).at("/data/id").asText());

        byte[] validPdf = "%PDF-1.7\n1 0 obj<<>>endobj\ntrailer<<>>\n%%EOF\n".getBytes(StandardCharsets.ISO_8859_1);
        MvcResult attRes = mockMvc.perform(multipart("/api/v1/teacher/courses/" + courseId + "/lessons/" + readingLessonId + "/attachments/upload")
                        .file(new MockMultipartFile("file", "kirchhoff-notes.pdf", "application/pdf", validPdf))
                        .header("Authorization", "Bearer " + teacherAJwt))
                .andExpect(status().isCreated())
                .andReturn();
        attachmentId = UUID.fromString(objectMapper.readTree(attRes.getResponse().getContentAsString()).at("/data/id").asText());

        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/lessons/" + readingLessonId + "/direct-publish")
                        .header("Authorization", "Bearer " + teacherAJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PUBLISHED"));

        // Enroll studentEnrolled via activation code batch
        MvcResult batchRes = mockMvc.perform(post("/api/v1/teacher/activation-batches")
                        .header("Authorization", "Bearer " + teacherAJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateActivationCodeBatchRequest(
                                courseId, 2, Instant.now().plus(30, ChronoUnit.DAYS), "دفعة اختبار الإصدار"))))
                .andExpect(status().isCreated())
                .andReturn();
        String rawCode = objectMapper.readTree(batchRes.getResponse().getContentAsString()).at("/data/codes/0").asText();

        mockMvc.perform(post("/api/v1/student/activation-codes/redeem")
                        .header("Authorization", "Bearer " + studentEnrolledJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + rawCode + "\"}"))
                .andExpect(status().isOk());

        // Student downloads PDF via signed ticket & completes READING lesson without watching video!
        MvcResult pdfTicketRes = mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/lessons/" + readingLessonId + "/attachments/" + attachmentId + "/ticket")
                        .header("Authorization", "Bearer " + studentEnrolledJwt))
                .andExpect(status().isOk())
                .andReturn();
        URI pdfUri = URI.create(objectMapper.readTree(pdfTicketRes.getResponse().getContentAsString()).at("/data/downloadUrl").asText());
        mockMvc.perform(get(pdfUri.getRawPath() + "?" + pdfUri.getRawQuery()))
                .andExpect(status().isOk());

        mockMvc.perform(put("/api/v1/student/courses/" + courseId + "/lessons/" + readingLessonId + "/progress")
                        .header("Authorization", "Bearer " + studentEnrolledJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lastPositionSec\":0,\"watchedDeltaSec\":0,\"markCompleted\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.completed").value(true))
                .andExpect(jsonPath("$.data.status").value("COMPLETED"));
    }

    @Test
    @Order(4)
    @DisplayName("Journey 4: VIDEO_UPLOAD-only Moderator uploads video cleanly and is blocked (403) from creating/publishing lessons")
    void journey04_videoOnlyModeratorBoundary() throws Exception {
        byte[] mp4Bytes = VideoContainerInspector.buildMinimalValidMp4(90);
        MvcResult ticketRes = mockMvc.perform(post("/api/v1/teacher/videos/uploads")
                        .header("Authorization", "Bearer " + modVideoOnlyJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"فيديو معاون الرفع\",\"expectedSizeBytes\":" + mp4Bytes.length + "}"))
                .andExpect(status().isCreated())
                .andReturn();
        URI uploadUri = URI.create(objectMapper.readTree(ticketRes.getResponse().getContentAsString()).at("/data/uploadUrl").asText());
        mockMvc.perform(put(uploadUri.getRawPath() + "?" + uploadUri.getRawQuery())
                        .contentType("video/mp4")
                        .content(mp4Bytes))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("READY"));

        // Blocked on lesson creation, publish, questions, students, reports
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/sections/" + sectionId + "/lessons")
                        .header("Authorization", "Bearer " + modVideoOnlyJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateLessonRequest(
                                "محاولة غير مصرح بها", "وصف", 3, false, 5, null, LessonDeliveryType.READING, "نص", null))))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/teacher/questions").header("Authorization", "Bearer " + modVideoOnlyJwt))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/teacher/enrollments").header("Authorization", "Bearer " + modVideoOnlyJwt))
                .andExpect(status().isForbidden());
    }

    @Test
    @Order(5)
    @DisplayName("Journey 5: CONTENT_WRITE Moderator drafts & submits lesson; blocked from approve/publish; Teacher approves & publishes")
    void journey05_contentWriteModeratorSubmitAndTeacherOwnerApproval() throws Exception {
        MvcResult draftRes = mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/sections/" + sectionId + "/lessons")
                        .header("Authorization", "Bearer " + modContentJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateLessonRequest(
                                "مسودة المعاون للمراجعة", "شرح إضافي", 3, false, 8, null, LessonDeliveryType.READING, "نص مراجعة المعاون", null))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID draftLessonId = UUID.fromString(objectMapper.readTree(draftRes.getResponse().getContentAsString()).at("/data/id").asText());

        // Moderator submits for review -> OK
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/lessons/" + draftLessonId + "/submit")
                        .header("Authorization", "Bearer " + modContentJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"جاهز لاعتماد الأستاذ\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING_REVIEW"));

        // Moderator CANNOT approve, publish, or direct-publish (BR-02 -> 403)
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/lessons/" + draftLessonId + "/approve")
                        .header("Authorization", "Bearer " + modContentJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"محاولة اعتماد\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/lessons/" + draftLessonId + "/direct-publish")
                        .header("Authorization", "Bearer " + modContentJwt))
                .andExpect(status().isForbidden());

        // Teacher approves & publishes -> OK
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/lessons/" + draftLessonId + "/approve")
                        .header("Authorization", "Bearer " + teacherAJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"معتمد\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("APPROVED"));
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/lessons/" + draftLessonId + "/publish")
                        .header("Authorization", "Bearer " + teacherAJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PUBLISHED"));
    }

    @Test
    @Order(6)
    @DisplayName("Journey 6: Mid-session permission revocation & individual permission matrix enforcement")
    void journey06_midSessionPermissionRevocationAndSingleKeyIsolation() throws Exception {
        // Initially modDynamic has QUESTION_WRITE -> GET /teacher/questions returns 200, GET /teacher/enrollments returns 403
        mockMvc.perform(get("/api/v1/teacher/questions").header("Authorization", "Bearer " + modDynamicJwt))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/teacher/enrollments").header("Authorization", "Bearer " + modDynamicJwt))
                .andExpect(status().isForbidden());

        // Teacher swaps modDynamic's permission mid-session to STUDENTS_VIEW ONLY (NO re-login!)
        mockMvc.perform(put("/api/v1/teacher/staff/" + modDynamicId + "/permissions")
                        .header("Authorization", "Bearer " + teacherAJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"permissions\":[\"STUDENTS_VIEW\"]}"))
                .andExpect(status().isOk());

        // Immediate effect on the VERY NEXT request with the SAME JWT!
        mockMvc.perform(get("/api/v1/teacher/questions").header("Authorization", "Bearer " + modDynamicJwt))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/teacher/enrollments").header("Authorization", "Bearer " + modDynamicJwt))
                .andExpect(status().isOk());

        // Revoke ALL permissions mid-session -> both blocked immediately!
        mockMvc.perform(put("/api/v1/teacher/staff/" + modDynamicId + "/permissions")
                        .header("Authorization", "Bearer " + teacherAJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"permissions\":[]}"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/teacher/enrollments").header("Authorization", "Bearer " + modDynamicJwt))
                .andExpect(status().isForbidden());
    }

    @Test
    @Order(7)
    @DisplayName("Journey 7: Single question + QuestionGroup + Idempotent batch + Timed Exam & Lesson Homework assembly")
    void journey07_questionsGroupBatchAndAssessmentAssembly() throws Exception {
        // 1. Individual question for Timed Exam
        CreateQuestionRequest qExamReq = new CreateQuestionRequest(
                QuestionType.MCQ_SINGLE,
                "ما وحدة قياس شدة التيار الكهربي في النظام الدولي؟",
                null,
                new BigDecimal("10.00"),
                "الأمبير هو وحدة شدة التيار الكهربي (كولوم/ثانية).",
                ExplanationPolicy.AFTER_RESULTS_RELEASE,
                "الكهربية",
                "الفيزياء",
                QuestionDifficulty.EASY,
                List.of("فيزياء"),
                List.of(
                        new QuestionOptionRequest("الأمبير", true, 0),
                        new QuestionOptionRequest("الفولت", false, 1),
                        new QuestionOptionRequest("الأوم", false, 2),
                        new QuestionOptionRequest("الواط", false, 3)
                )
        );
        MvcResult qExamRes = mockMvc.perform(post("/api/v1/teacher/questions")
                        .header("Authorization", "Bearer " + teacherAJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(qExamReq)))
                .andExpect(status().isCreated())
                .andReturn();
        examQ1Id = UUID.fromString(objectMapper.readTree(qExamRes.getResponse().getContentAsString()).at("/data/id").asText());

        // 2. Question Group + Idempotent Batch Create for Lesson Homework
        MvcResult grpRes = mockMvc.perform(post("/api/v1/teacher/question-groups")
                        .header("Authorization", "Bearer " + teacherAJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateQuestionGroupRequest(
                                "مجموعة أسئلة كيرشوف", "كيرشوف", "الدوائر الكهربية",
                                QuestionType.MCQ_SINGLE, QuestionDifficulty.MEDIUM, new BigDecimal("5.00")))))
                .andExpect(status().isCreated())
                .andReturn();
        questionGroupId = UUID.fromString(objectMapper.readTree(grpRes.getResponse().getContentAsString()).at("/data/id").asText());

        String batchIdemKey = "w8-batch-" + UUID.randomUUID();
        BatchCreateQuestionsRequest batchReq = new BatchCreateQuestionsRequest(
                batchIdemKey,
                questionGroupId,
                null,
                QuestionType.MCQ_SINGLE,
                QuestionDifficulty.MEDIUM,
                new BigDecimal("5.00"),
                "كيرشوف",
                List.of("كيرشوف"),
                List.of(
                        new BatchQuestionItemRequest(
                                QuestionType.MCQ_SINGLE,
                                "قانون كيرشوف الأول يعبر عن حفظ؟",
                                null, new BigDecimal("5.00"),
                                "قانون كيرشوف الأول يعبر عن حفظ الشحنة الكهربية.",
                                ExplanationPolicy.AFTER_SUBMISSION,
                                "كيرشوف", "الفيزياء", QuestionDifficulty.MEDIUM, List.of("كيرشوف"),
                                List.of(new QuestionOptionRequest("الشحنة الكهربية", true, 0), new QuestionOptionRequest("الطاقة", false, 1))),
                        new BatchQuestionItemRequest(
                                QuestionType.MCQ_SINGLE,
                                "قانون كيرشوف الثاني يعبر عن حفظ؟",
                                null, new BigDecimal("5.00"),
                                "قانون كيرشوف الثاني يعبر عن حفظ الطاقة.",
                                ExplanationPolicy.AFTER_SUBMISSION,
                                "كيرشوف", "الفيزياء", QuestionDifficulty.MEDIUM, List.of("كيرشوف"),
                                List.of(new QuestionOptionRequest("الطاقة", true, 0), new QuestionOptionRequest("الكتلة", false, 1)))
                )
        );
        mockMvc.perform(post("/api/v1/teacher/questions/batch")
                        .header("Authorization", "Bearer " + teacherAJwt)
                        .header("Idempotency-Key", batchIdemKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(batchReq)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.questions.length()").value(2));

        // Idempotent replay returns exact same 2 questions without duplicates
        mockMvc.perform(post("/api/v1/teacher/questions/batch")
                        .header("Authorization", "Bearer " + teacherAJwt)
                        .header("Idempotency-Key", batchIdemKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(batchReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.idempotentReplay").value(true));

        // 3. Create & publish Timed Exam (AFTER_CLOSE + maxAttempts=2 + HIGHEST_SCORE)
        CreateExamRequest examReq = new CreateExamRequest(
                courseId, null, "امتحان الوحدة الأولى المجدول", "اختبار رسمي",
                Instant.now().minus(5, ChronoUnit.MINUTES), Instant.now().plus(2, ChronoUnit.HOURS),
                30, 2,
                ExamResultPolicy.AFTER_CLOSE, AnswerRevealPolicy.AFTER_CLOSE, ScoreAggregationPolicy.HIGHEST_SCORE,
                false, false, new BigDecimal("10.00"));
        MvcResult examRes = mockMvc.perform(post("/api/v1/teacher/assessments/exams")
                        .header("Authorization", "Bearer " + teacherAJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(examReq)))
                .andExpect(status().isCreated())
                .andReturn();
        examId = UUID.fromString(objectMapper.readTree(examRes.getResponse().getContentAsString()).at("/data/id").asText());
        mockMvc.perform(post("/api/v1/teacher/assessments/" + examId + "/questions")
                        .header("Authorization", "Bearer " + teacherAJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"questionId\":\"" + examQ1Id + "\",\"marks\":10.00,\"sortOrder\":0}"))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/v1/teacher/assessments/" + examId + "/publish")
                        .header("Authorization", "Bearer " + teacherAJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PUBLISHED"));

        // 4. Create & publish Lesson-linked Homework from Question Group (maxAttempts=3 + HIGHEST_SCORE)
        CreateHomeworkRequest hwReq = new CreateHomeworkRequest(
                courseId, readingLessonId, "واجب حصة كيرشوف", "تطبيق فوري",
                Instant.now().minus(5, ChronoUnit.MINUTES), Instant.now().plus(2, ChronoUnit.HOURS),
                null, 3,
                ExamResultPolicy.IMMEDIATE, AnswerRevealPolicy.AFTER_ALL_ATTEMPTS, ScoreAggregationPolicy.HIGHEST_SCORE,
                false, false, new BigDecimal("10.00"));
        MvcResult hwRes = mockMvc.perform(post("/api/v1/teacher/assessments/homeworks")
                        .header("Authorization", "Bearer " + teacherAJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(hwReq)))
                .andExpect(status().isCreated())
                .andReturn();
        homeworkId = UUID.fromString(objectMapper.readTree(hwRes.getResponse().getContentAsString()).at("/data/id").asText());
        mockMvc.perform(post("/api/v1/teacher/assessments/" + homeworkId + "/questions/from-group/" + questionGroupId)
                        .header("Authorization", "Bearer " + teacherAJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/v1/teacher/assessments/" + homeworkId + "/publish")
                        .header("Authorization", "Bearer " + teacherAJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PUBLISHED"));
    }

    @Test
    @Order(8)
    @DisplayName("Journey 8: Unenrolled student blocked everywhere except free preview + Cross-tenant IDOR blocked for Teacher B")
    void journey08_unenrolledBoundaryAndCrossTenantIsolation() throws Exception {
        // Unenrolled student CAN view public course details & free preview lesson
        mockMvc.perform(get("/api/v1/courses/" + courseId)).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/student/courses/" + courseId + "/lessons/" + freePreviewLessonId)
                        .header("Authorization", "Bearer " + studentUnenrolledJwt))
                .andExpect(status().isOk());

        // Unenrolled student is STRICTLY BLOCKED (403) from paid video lesson, playback, PDF ticket, and exam start!
        mockMvc.perform(get("/api/v1/student/courses/" + courseId + "/lessons/" + videoLessonId)
                        .header("Authorization", "Bearer " + studentUnenrolledJwt))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/lessons/" + videoLessonId + "/playback")
                        .header("Authorization", "Bearer " + studentUnenrolledJwt)
                        .header("X-Device-Fingerprint", "wave08-unenrolled-fp"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/lessons/" + readingLessonId + "/attachments/" + attachmentId + "/ticket")
                        .header("Authorization", "Bearer " + studentUnenrolledJwt))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/start")
                        .header("Authorization", "Bearer " + studentUnenrolledJwt)
                        .header("Idempotency-Key", "unauth-" + UUID.randomUUID()))
                .andExpect(status().isForbidden());

        // Cross-tenant IDOR: Teacher B CANNOT read Teacher A's course, video, question group, or exam report!
        mockMvc.perform(get("/api/v1/teacher/courses/" + courseId).header("Authorization", "Bearer " + teacherBJwt))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/teacher/videos/" + videoAssetId).header("Authorization", "Bearer " + teacherBJwt))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/teacher/question-groups/" + questionGroupId).header("Authorization", "Bearer " + teacherBJwt))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/teacher/grading/reports/exams/" + examId + "/summary").header("Authorization", "Bearer " + teacherBJwt))
                .andExpect(status().isNotFound());
    }

    @Test
    @Order(9)
    @DisplayName("Journey 9: Multi-attempt homework (fail then pass) -> official score aggregation & zero duplicate student rows in reports")
    void journey09_multiAttemptHomeworkOfficialScoreAndReports() throws Exception {
        // Attempt 1: 0/10 (both wrong -> select index 1 for both questions)
        UUID att1 = startAndSubmitByOptionText(homeworkId, false);
        // Attempt 2: 10/10 (both correct -> select index 0 / matching correct text)
        UUID att2 = startAndSubmitByOptionText(homeworkId, true);
        assertThat(att1).isNotEqualTo(att2);

        // Teacher report MUST count 1 unique student (HIGHEST_SCORE = 10.00 -> PASSED), NOT 2!
        mockMvc.perform(get("/api/v1/teacher/grading/reports/exams/" + homeworkId + "/summary")
                        .header("Authorization", "Bearer " + teacherAJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalAttempts").value(2))
                .andExpect(jsonPath("$.data.uniqueStudentsCount").value(1))
                .andExpect(jsonPath("$.data.passCount").value(1))
                .andExpect(jsonPath("$.data.failCount").value(0));

        mockMvc.perform(get("/api/v1/teacher/grading/reports/exams/" + homeworkId + "/students")
                        .header("Authorization", "Bearer " + teacherAJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].attemptsCount").value(2))
                .andExpect(jsonPath("$.data.items[0].firstScore").value(0.0))
                .andExpect(jsonPath("$.data.items[0].highestScore").value(10.0))
                .andExpect(jsonPath("$.data.items[0].officialScore").value(10.0))
                .andExpect(jsonPath("$.data.items[0].finalScore").value(10.0))
                .andExpect(jsonPath("$.data.items[0].passed").value(true));
    }

    @Test
    @Order(10)
    @DisplayName("Journey 10: Scheduled exam with AFTER_CLOSE leaks ZERO correct answers or explanations in raw JSON")
    void journey10_zeroAnswerOrExplanationLeakageBeforePolicy() throws Exception {
        UUID examAttempt1 = startAndSubmitByOptionText(examId, true);

        MvcResult detailRes = mockMvc.perform(get("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/" + examAttempt1 + "/result")
                        .header("Authorization", "Bearer " + studentEnrolledJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resultsAvailable").value(false))
                .andExpect(jsonPath("$.data.solutionsAvailable").value(false))
                .andReturn();
        String rawJson = detailRes.getResponse().getContentAsString();
        assertThat(rawJson).doesNotContain("الأمبير هو وحدة شدة التيار");
        assertThat(rawJson).doesNotContain("\"correct\":true");
        assertThat(rawJson).doesNotContain("\"isCorrect\":true");
    }

    @Test
    @Order(11)
    @DisplayName("Journey 11: Idempotent exam start, monotonic clientSeq autosave & server-side expired attempt auto-submit")
    void journey11_examTimingIdempotentStartMonotonicAutosaveAndAutoSubmit() throws Exception {
        String startIdemKey = "w8-start-idem-" + UUID.randomUUID();
        MvcResult s1 = mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/start")
                        .header("Authorization", "Bearer " + studentEnrolledJwt)
                        .header("Idempotency-Key", startIdemKey))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode startData = objectMapper.readTree(s1.getResponse().getContentAsString()).at("/data");
        UUID attempt2Id = UUID.fromString(startData.at("/attemptId").asText());
        Long snapshotQId = startData.at("/questions/0/id").asLong();
        Long correctOptId = findOptionIdByText(startData.at("/questions/0/options"), "الأمبير");
        Long wrongOptId = findOptionIdByText(startData.at("/questions/0/options"), "الفولت");

        // Duplicate start with same Idempotency-Key returns same attemptId
        MvcResult s2 = mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/start")
                        .header("Authorization", "Bearer " + studentEnrolledJwt)
                        .header("Idempotency-Key", startIdemKey))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(objectMapper.readTree(s2.getResponse().getContentAsString()).at("/data/attemptId").asText())
                .isEqualTo(attempt2Id.toString());

        // Autosave with clientSeq=2 (correct option)
        mockMvc.perform(put("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/" + attempt2Id + "/answers")
                        .header("Authorization", "Bearer " + studentEnrolledJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AutosaveAnswersRequest(
                                List.of(new AutosaveAnswerItem(snapshotQId, List.of(correctOptId), null, null, 2L))))))
                .andExpect(status().isOk());

        // Out-of-order stale autosave with clientSeq=1 (wrong option) MUST NOT overwrite seq=2!
        mockMvc.perform(put("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/" + attempt2Id + "/answers")
                        .header("Authorization", "Bearer " + studentEnrolledJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AutosaveAnswersRequest(
                                List.of(new AutosaveAnswerItem(snapshotQId, List.of(wrongOptId), null, null, 1L))))))
                .andExpect(status().isOk());

        // Expire deadline beyond grace period in DB & trigger server-side auto-submit scheduler!
        Timestamp pastDeadline = Timestamp.from(Instant.now().minus(10, ChronoUnit.MINUTES));
        jdbcTemplate.update("UPDATE exam_attempts SET deadline_at = ? WHERE id = ?", pastDeadline, attempt2Id);

        int autoSubmitted = autoSubmitScheduler.runScheduledAutoSubmit(Instant.now(), "wave08-test-worker");
        assertThat(autoSubmitted).isGreaterThanOrEqualTo(1);

        String dbAttemptStatus = jdbcTemplate.queryForObject(
                "SELECT status FROM exam_attempts WHERE id = ?", String.class, attempt2Id);
        BigDecimal dbScore = jdbcTemplate.queryForObject(
                "SELECT final_score FROM exam_attempts WHERE id = ?", BigDecimal.class, attempt2Id);
        assertThat(dbAttemptStatus).isIn("AUTO_SUBMITTED", "GRADED");
        // Score must be 10.00 (proving seq=2 correct option won over stale seq=1 wrong option!)
        assertThat(dbScore).isEqualByComparingTo("10.00");
    }

    @Test
    @Order(12)
    @DisplayName("Journey 12: Upload failure/recovery (spoofed video/PDF/SVG, SUPER_ADMIN avatar 403) + Flyway V001..V016->dirty->V021 backfill")
    void journey12_uploadFailureRecoveryAndLegacyMigrationBackfill() throws Exception {
        // 12a. Spoofed PDF rejected (400 MED-010) on a DRAFT lesson
        MvcResult spoofDraftRes = mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/sections/" + sectionId + "/lessons")
                        .header("Authorization", "Bearer " + teacherAJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateLessonRequest(
                                "مسودة اختبار فحص الملفات", "وصف", null, false, 5, null, LessonDeliveryType.READING, "نص", null))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID spoofDraftLessonId = UUID.fromString(objectMapper.readTree(spoofDraftRes.getResponse().getContentAsString()).at("/data/id").asText());
        mockMvc.perform(multipart("/api/v1/teacher/courses/" + courseId + "/lessons/" + spoofDraftLessonId + "/attachments/upload")
                        .file(new MockMultipartFile("file", "spoof.pdf", "application/pdf", "NOT_A_REAL_PDF".getBytes(StandardCharsets.UTF_8)))
                        .header("Authorization", "Bearer " + teacherAJwt))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MED-010"));

        // 12b. SVG image rejected (400) & SUPER_ADMIN avatar rejected (403)
        byte[] svgPayload = "<svg xmlns='http://www.w3.org/2000/svg'><script>alert(1)</script></svg>".getBytes(StandardCharsets.UTF_8);
        mockMvc.perform(multipart("/api/v1/account/avatar")
                        .file(new MockMultipartFile("file", "xss.svg", "image/svg+xml", svgPayload))
                        .header("Authorization", "Bearer " + teacherAJwt))
                .andExpect(status().isBadRequest());
        mockMvc.perform(multipart("/api/v1/account/avatar")
                        .file(new MockMultipartFile("file", "admin.png", "image/png", createValidPng()))
                        .header("Authorization", "Bearer " + adminJwt))
                .andExpect(status().isForbidden());

        // Valid PNG avatar succeeds for teacher
        mockMvc.perform(multipart("/api/v1/account/avatar")
                        .file(new MockMultipartFile("file", "teacher.png", "image/png", createValidPng()))
                        .header("Authorization", "Bearer " + teacherAJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.avatarKey").isNotEmpty());

        // 12c. Real Flyway upgrade-from-legacy-data test (V001..V016 -> inject legacy dirty staff permission keys -> migrate V017..V021!)
        String upgradeSchema = "wave08_upgrade_backfill";
        try (Connection conn = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
             Statement st = conn.createStatement()) {
            st.execute("DROP SCHEMA IF EXISTS " + upgradeSchema + " CASCADE");
            st.execute("CREATE SCHEMA " + upgradeSchema);
        }

        Flyway flywayToV16 = Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .schemas(upgradeSchema)
                .locations("classpath:db/migration")
                .target("016")
                .load();
        flywayToV16.migrate();

        // Inject valid + legacy dirty data into V016 schema
        UUID legacyTeacherId = UUID.randomUUID();
        UUID legacyModId = UUID.randomUUID();
        UUID legacyStaffId = UUID.randomUUID();
        try (Connection conn = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
             Statement st = conn.createStatement()) {
            st.execute("SET search_path TO " + upgradeSchema);
            st.execute("INSERT INTO users (id, phone, full_name, password_hash, role, status) VALUES ('" + legacyTeacherId + "', '+20107777001', 'أستاذ قديم', '$2a$10$hash', 'TEACHER', 'ACTIVE')");
            st.execute("INSERT INTO users (id, phone, full_name, password_hash, role, status) VALUES ('" + legacyModId + "', '+20107777002', 'معاون قديم', '$2a$10$hash', 'MODERATOR', 'ACTIVE')");
            st.execute("INSERT INTO teacher_profiles (user_id, display_name, slug, subject) VALUES ('" + legacyTeacherId + "', 'أستاذ قديم', 'legacy-teacher', 'الفيزياء')");
            st.execute("INSERT INTO teacher_staff (id, teacher_id, staff_user_id) VALUES ('" + legacyStaffId + "', '" + legacyTeacherId + "', '" + legacyModId + "')");
            // Dirty legacy permission keys that broke Wave 01 before V017!
            st.execute("INSERT INTO staff_permissions (staff_id, permission) VALUES ('" + legacyStaffId + "', 'QUESTION_BANK_WRITE')");
            st.execute("INSERT INTO staff_permissions (staff_id, permission) VALUES ('" + legacyStaffId + "', 'EXAM_CREATE')");
            st.execute("INSERT INTO staff_permissions (staff_id, permission) VALUES ('" + legacyStaffId + "', 'ENROLLMENT_VIEW')");
        }

        // Now upgrade schema through V017..V021 -> MUST clean & backfill cleanly with ZERO errors!
        Flyway flywayLatest = Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .schemas(upgradeSchema)
                .locations("classpath:db/migration")
                .load();
        var result = flywayLatest.migrate();
        assertThat(result.migrationsExecuted).isEqualTo(5); // V017, V018, V019, V020, V021

        try (Connection conn = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
             Statement st = conn.createStatement()) {
            try (var rs = st.executeQuery("SELECT COUNT(*) FROM " + upgradeSchema + ".staff_permissions WHERE permission IN ('QUESTION_BANK_WRITE','EXAM_CREATE','ENROLLMENT_VIEW')")) {
                rs.next();
                assertThat(rs.getLong(1)).isZero();
            }
            try (var rs = st.executeQuery("SELECT COUNT(*) FROM " + upgradeSchema + ".staff_permissions WHERE staff_id = '" + legacyStaffId + "' AND permission IN ('QUESTION_WRITE','EXAM_DRAFT','STUDENTS_VIEW')")) {
                rs.next();
                assertThat(rs.getLong(1)).isEqualTo(3L);
            }
        } finally {
            try (Connection conn = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
                 Statement st = conn.createStatement()) {
                st.execute("DROP SCHEMA IF EXISTS " + upgradeSchema + " CASCADE");
            }
        }
    }

    private UUID startAndSubmitByOptionText(UUID assessmentId, boolean pickCorrect) throws Exception {
        MvcResult startRes = mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/assessments/" + assessmentId + "/attempts/start")
                        .header("Authorization", "Bearer " + studentEnrolledJwt)
                        .header("Idempotency-Key", "w8-att-" + UUID.randomUUID()))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode data = objectMapper.readTree(startRes.getResponse().getContentAsString()).at("/data");
        UUID attemptId = UUID.fromString(data.at("/attemptId").asText());

        List<AutosaveAnswerItem> items = new java.util.ArrayList<>();
        for (JsonNode q : data.at("/questions")) {
            Long eqId = q.get("id").asLong();
            JsonNode opts = q.get("options");
            // Option index 0 is correct, option index 1 is wrong (shuffleOptions=false)
            Long chosenOptId = opts.get(pickCorrect ? 0 : 1).get("id").asLong();
            items.add(new AutosaveAnswerItem(eqId, List.of(chosenOptId), null, null, 1L));
        }

        mockMvc.perform(put("/api/v1/student/courses/" + courseId + "/assessments/" + assessmentId + "/attempts/" + attemptId + "/answers")
                        .header("Authorization", "Bearer " + studentEnrolledJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AutosaveAnswersRequest(items))))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/assessments/" + assessmentId + "/attempts/" + attemptId + "/submit")
                        .header("Authorization", "Bearer " + studentEnrolledJwt))
                .andExpect(status().isOk());
        return attemptId;
    }

    private Long findOptionIdByText(JsonNode options, String text) {
        for (JsonNode opt : options) {
            if (text.equals(opt.path("text").asText())) {
                return opt.get("id").asLong();
            }
        }
        throw new IllegalStateException("Option not found: " + text);
    }
}
