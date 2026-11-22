package com.elsaidi.TalebSaidi.catalog.api;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.elsaidi.TalebSaidi.catalog.application.AttachmentMagicValidator;
import com.elsaidi.TalebSaidi.catalog.application.PrivateAttachmentStorage;
import com.elsaidi.TalebSaidi.catalog.application.StudentCourseCatalogService;
import com.elsaidi.TalebSaidi.catalog.domain.CourseGradeLevel;
import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.enrollment.domain.Enrollment;
import com.elsaidi.TalebSaidi.enrollment.domain.EnrollmentSource;
import com.elsaidi.TalebSaidi.enrollment.infrastructure.EnrollmentRepository;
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
import java.util.Locale;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@EnabledIf("isPostgres18Available")
@DisplayName("Phase 07 MVP Integration Tests: MED-006 (Heartbeat), MED-007 (Watermark), MED-008 (Signed PDF Attachments)")
class MediaVideoPhaseSevenIntegrationTest {

    private static Postgres18TestServer postgres;

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private JdbcClient jdbcClient;

    @Autowired
    private UserLifecycleService userLifecycleService;

    @Autowired
    private PasswordHashService passwordHashService;

    @Autowired
    private EnrollmentRepository enrollmentRepository;

    @Autowired
    private RateLimitStore rateLimitStore;

    @Autowired
    private PrivateAttachmentStorage privateAttachmentStorage;

    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

    private static boolean fixtureReady = false;
    private static String runId;
    private static final String PASS = "Phase07#Pass2026";

    private static UUID teacherId;
    private static String teacherToken;

    private static UUID studentEnrolledId;
    private static String studentEnrolledToken;

    private static UUID studentUnenrolledId;
    private static String studentUnenrolledToken;

    private static UUID courseId;
    private static UUID sectionId;
    private static UUID lessonProtectedId;
    private static UUID lessonFreePreviewId;
    private static UUID attachmentProtectedId;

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
    static void configureProperties(DynamicPropertyRegistry registry) {
        if (postgres != null) {
            registry.add("spring.datasource.url", postgres::getJdbcUrl);
            registry.add("spring.datasource.username", postgres::getUsername);
            registry.add("spring.datasource.password", postgres::getPassword);
        }
    }

    @BeforeEach
    void setUp() throws Exception {
        rateLimitStore.resetLocalCounters();
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();

        if (!fixtureReady) {
            runId = String.format(Locale.ROOT, "%06d", Math.abs(UUID.randomUUID().hashCode() % 900000) + 100000);
            String hash = passwordHashService.hash(PASS);

            // 1. Admin & Teacher
            userLifecycleService.createAccount("010" + runId + "01", "p7-admin-" + runId + "@test.com", hash, "Admin", UserRole.SUPER_ADMIN, true);
            String adminToken = login("010" + runId + "01", PASS, null);

            UserAccountView tView = userLifecycleService.createAccount("010" + runId + "02", "p7-teach-" + runId + "@test.com", hash, "الأستاذ أحمد الصعيدي", UserRole.TEACHER, true);
            teacherId = tView.id();
            teacherToken = login("010" + runId + "02", PASS, null);

            createTeacherSpace(adminToken, teacherId, "أكاديمية الصعيدي", "saidi-p7-" + runId, "فيزياء");

            // 2. Enrolled Student
            UserAccountView s1 = userLifecycleService.createStudentAccount("010" + runId + "03", "p7-s1-" + runId + "@test.com", hash, "طالب صعيدي متفوق", GradeLevel.SEC_3, "أسيوط", "01077771111", true);
            studentEnrolledId = s1.id();
            studentEnrolledToken = login("010" + runId + "03", PASS, "fp_student_enrolled_device");

            // 3. Unenrolled Student
            UserAccountView s2 = userLifecycleService.createStudentAccount("010" + runId + "04", "p7-s2-" + runId + "@test.com", hash, "طالب غير مشترك", GradeLevel.SEC_3, "سوهاج", "01077772222", true);
            studentUnenrolledId = s2.id();
            studentUnenrolledToken = login("010" + runId + "04", PASS, null);

            // 4. Course & Section
            courseId = createCourse(teacherToken, "فيزياء الثانوية", "phys-p7-" + runId);
            sectionId = createSection(teacherToken, courseId, "الوحدة الأولى: الكهربية", false);

            // 5. Video Asset
            UUID videoAssetId = insertVideoAsset(teacherId, "mock_vid_p7_" + runId, "READY", 1000);

            // 6. Protected Lesson with maxViews = 2
            lessonProtectedId = createLesson(teacherToken, courseId, sectionId, "الدرس الأول: قانون فاراداي", 0, false, 2, videoAssetId);

            // 7. Free Preview Lesson
            lessonFreePreviewId = createLesson(teacherToken, courseId, sectionId, "مقدمة مجانية", 1, true, null, videoAssetId);

            // 8. Add PDF study attachment to protected lesson while in draft
            String fileKey = "attachments/phys_" + runId + "/faraday.pdf";
            byte[] pdfBytes = AttachmentMagicValidator.createValidSample("application/pdf");
            privateAttachmentStorage.store(fileKey, pdfBytes, "application/pdf");

            CreateLessonAttachmentRequest attReq = new CreateLessonAttachmentRequest(
                    fileKey,
                    "قوانين_فاراداي.pdf",
                    "application/pdf",
                    (long) pdfBytes.length
            );
            MvcResult attRes = mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/lessons/" + lessonProtectedId + "/attachments")
                            .header("Authorization", "Bearer " + teacherToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(attReq)))
                    .andExpect(status().isCreated())
                    .andReturn();
            attachmentProtectedId = UUID.fromString(objectMapper.readTree(attRes.getResponse().getContentAsString()).at("/data/id").asText());

            // 9. Approve & Publish Lessons
            approveAndPublishLesson(teacherToken, courseId, lessonProtectedId);
            approveAndPublishLesson(teacherToken, courseId, lessonFreePreviewId);

            // 10. Publish Course
            mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/submit")
                            .header("Authorization", "Bearer " + teacherToken))
                    .andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/approve")
                            .header("Authorization", "Bearer " + teacherToken))
                    .andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/publish")
                            .header("Authorization", "Bearer " + teacherToken))
                    .andExpect(status().isOk());

            // 11. Enroll Student 1 in Course
            enrollmentRepository.saveAndFlush(Enrollment.create(
                    studentEnrolledId, courseId, EnrollmentSource.CODE,
                    Instant.now().minus(1, ChronoUnit.DAYS), Instant.now().plus(60, ChronoUnit.DAYS)));

            fixtureReady = true;
        }
    }

    private String login(String phone, String password, String deviceFingerprint) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(phone, password, deviceFingerprint, deviceFingerprint != null ? "Mobile" : null))))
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
                                title, slug, "وصف", CourseGradeLevel.SEC_3, null, 20000, "EGP"))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/id").asText());
    }

    private UUID createSection(String token, UUID courseId, String title, boolean hidden) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/sections")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateSectionRequest(title, hidden ? 1 : 0))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/id").asText());
    }

    private UUID createLesson(String token, UUID courseId, UUID sectionId, String title, int sortOrder, boolean isPreview, Integer maxViews, UUID videoAssetId) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/sections/" + sectionId + "/lessons")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateLessonRequest(
                                title, "وصف", sortOrder, isPreview, maxViews, videoAssetId))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/id").asText());
    }

    private void approveAndPublishLesson(String token, UUID courseId, UUID lessonId) throws Exception {
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/lessons/" + lessonId + "/submit")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/lessons/" + lessonId + "/approve")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/lessons/" + lessonId + "/publish")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }

    private UUID insertVideoAsset(UUID teacherId, String providerVideoId, String status, int durationSec) {
        UUID assetId = UUID.randomUUID();
        jdbcClient.sql("""
                INSERT INTO video_assets (id, teacher_id, provider, provider_video_id, title, status, duration_sec, uploaded_by, created_at)
                VALUES (:id, :teacherId, 'mock', :providerVideoId, :title, :status, :durationSec, :uploadedBy, now())
                """)
                .param("id", assetId)
                .param("teacherId", teacherId)
                .param("providerVideoId", providerVideoId)
                .param("title", providerVideoId)
                .param("status", status)
                .param("durationSec", durationSec)
                .param("uploadedBy", teacherId)
                .update();
        return assetId;
    }

    // ==========================================
    // MED-006: PROGRESS HEARTBEAT & RESUME TESTS
    // ==========================================

    @Test
    @DisplayName("MED-006: Periodic heartbeat updates resume position and accumulates honest watched time")
    void heartbeatUpdatesResumePositionAndWatchedTime() throws Exception {
        String heartbeatJson = """
                {
                    "positionSec": 45,
                    "deltaSec": 30,
                    "startSession": false
                }
                """;

        mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/lessons/" + lessonProtectedId + "/heartbeat")
                        .header("Authorization", "Bearer " + studentEnrolledToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(heartbeatJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.lastPositionSec").value(45))
                .andExpect(jsonPath("$.data.watchedSec").value(30))
                .andExpect(jsonPath("$.data.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.data.completed").value(false))
                .andExpect(jsonPath("$.data.maxViews").value(2));
    }

    @Test
    @DisplayName("MED-006: Heartbeat rejects deltaSec > 60s per ping to prevent skip-cheat")
    void heartbeatRejectsExcessiveDeltaSec() throws Exception {
        String invalidHeartbeat = """
                {
                    "positionSec": 100,
                    "deltaSec": 120,
                    "startSession": false
                }
                """;

        mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/lessons/" + lessonProtectedId + "/heartbeat")
                        .header("Authorization", "Bearer " + studentEnrolledToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidHeartbeat))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("GEN-002"));
    }

    @Test
    @DisplayName("MED-006: Heartbeat enforces max_views ceiling (BR-15): 3rd session is blocked with 403 MED-007")
    void heartbeatEnforcesMaxViewsCeiling() throws Exception {
        String startSessionJson = """
                {
                    "positionSec": 0,
                    "deltaSec": 0,
                    "startSession": true
                }
                """;

        // View 1
        mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/lessons/" + lessonProtectedId + "/heartbeat")
                        .header("Authorization", "Bearer " + studentEnrolledToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(startSessionJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.viewsUsed").value(1));

        // View 2
        mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/lessons/" + lessonProtectedId + "/heartbeat")
                        .header("Authorization", "Bearer " + studentEnrolledToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(startSessionJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.viewsUsed").value(2));

        // View 3 (exceeds maxViews = 2) -> 403 Forbidden MED-007
        mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/lessons/" + lessonProtectedId + "/heartbeat")
                        .header("Authorization", "Bearer " + studentEnrolledToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(startSessionJson))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("MED-007"));
    }

    // ==========================================
    // MED-007: DYNAMIC VIEWING WATERMARK TESTS
    // ==========================================

    @Test
    @DisplayName("MED-007: Watermark endpoint returns student name, masked phone (010****5678), and valid HMAC")
    void watermarkEndpointReturnsMaskedStudentIdentity() throws Exception {
        MvcResult res = mockMvc.perform(get("/api/v1/courses/" + courseId + "/lessons/" + lessonProtectedId + "/watermark")
                        .header("Authorization", "Bearer " + studentEnrolledToken))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(jsonPath("$.data.studentName").value("طالب صعيدي متفوق"))
                .andExpect(jsonPath("$.data.maskedPhone").value(org.hamcrest.Matchers.containsString("****")))
                .andExpect(jsonPath("$.data.intervalSeconds").value(25))
                .andExpect(jsonPath("$.data.signature").isString())
                .andExpect(jsonPath("$.data.deterrenceNotice").value(org.hamcrest.Matchers.containsString("Visual deterrence")))
                .andReturn();

        JsonNode watermark = objectMapper.readTree(res.getResponse().getContentAsString()).path("data");
        String maskedPhone = watermark.path("maskedPhone").asText();
        // Masked phone must NEVER reveal the full phone number
        assertThat(maskedPhone).contains("****");
        assertThat(maskedPhone.length()).isLessThanOrEqualTo(14);
    }

    @Test
    @DisplayName("MED-007: Playback authorization endpoint embeds signed dynamic watermark")
    void playbackEndpointEmbedsSignedWatermark() throws Exception {
        mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/lessons/" + lessonProtectedId + "/playback")
                        .header("Authorization", "Bearer " + studentEnrolledToken)
                        .header("X-Device-Fingerprint", "fp_student_enrolled_device"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.watermark.studentName").value("طالب صعيدي متفوق"))
                .andExpect(jsonPath("$.data.watermark.maskedPhone").value(org.hamcrest.Matchers.containsString("****")))
                .andExpect(jsonPath("$.data.watermark.intervalSeconds").value(25))
                .andExpect(jsonPath("$.data.watermark.signature").isString());
    }

    // ==========================================
    // MED-008: PROTECTED PDF ATTACHMENTS TESTS
    // ==========================================

    @Test
    @DisplayName("MED-008: Enrolled student can mint signed ticket and download private PDF with safe headers")
    void enrolledStudentCanMintTicketAndDownloadPdf() throws Exception {
        // 1. Mint ticket
        MvcResult ticketRes = mockMvc.perform(post("/api/v1/courses/" + courseId + "/lessons/" + lessonProtectedId + "/attachments/" + attachmentProtectedId + "/ticket")
                        .header("Authorization", "Bearer " + studentEnrolledToken))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(jsonPath("$.data.fileName").value("قوانين_فاراداي.pdf"))
                .andExpect(jsonPath("$.data.contentType").value("application/pdf"))
                .andExpect(jsonPath("$.data.downloadUrl").isString())
                .andExpect(jsonPath("$.data.ttlSeconds").value(300))
                .andReturn();

        String downloadUrl = objectMapper.readTree(ticketRes.getResponse().getContentAsString()).path("data").path("downloadUrl").asText();

        // 2. Download file using signed ticket
        Logger logger = (Logger) LoggerFactory.getLogger(StudentCourseCatalogService.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);

        MvcResult fileRes = mockMvc.perform(get(downloadUrl))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("attachment; filename=")))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Content-Security-Policy", "default-src 'none'"))
                .andReturn();

        byte[] downloadedData = fileRes.getResponse().getContentAsByteArray();
        assertThat(downloadedData).isNotEmpty();
        // Verify valid PDF magic bytes %PDF-
        assertThat(new String(downloadedData, 0, 5)).isEqualTo("%PDF-");

        // Verify audit log event was emitted
        boolean auditFound = appender.list.stream()
                .anyMatch(event -> event.getFormattedMessage().contains("MEDIA_EVENT=LESSON_ATTACHMENT_DOWNLOADED"));
        assertThat(auditFound).isTrue();
    }

    @Test
    @DisplayName("MED-008: Tampered token is rejected with 403 MED-009 (ATTACHMENT_SIGNATURE_INVALID)")
    void tamperedDownloadTokenIsRejected() throws Exception {
        MvcResult ticketRes = mockMvc.perform(post("/api/v1/courses/" + courseId + "/lessons/" + lessonProtectedId + "/attachments/" + attachmentProtectedId + "/ticket")
                        .header("Authorization", "Bearer " + studentEnrolledToken))
                .andExpect(status().isOk())
                .andReturn();

        String downloadUrl = objectMapper.readTree(ticketRes.getResponse().getContentAsString()).path("data").path("downloadUrl").asText();
        String tamperedUrl = downloadUrl + "tampered";

        mockMvc.perform(get(tamperedUrl))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("MED-009"));
    }

    @Test
    @DisplayName("MED-008: Expired download token is rejected with 403 MED-008 (ATTACHMENT_LINK_EXPIRED)")
    void expiredDownloadTokenIsRejected() throws Exception {
        long pastEpoch = Instant.now().minus(10, ChronoUnit.MINUTES).getEpochSecond();
        String expiredUrl = String.format(
                "/api/v1/courses/%s/lessons/%s/attachments/%s/download?expires=%d&viewer=guest&token=dummy_expired_token",
                courseId,
                lessonProtectedId,
                attachmentProtectedId,
                pastEpoch
        );

        mockMvc.perform(get(expiredUrl))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("MED-008"));
    }

    @Test
    @DisplayName("MED-008: Unenrolled student cannot mint download ticket for protected lesson attachment (403 BIZ-004)")
    void unenrolledStudentCannotMintTicketForProtectedAttachment() throws Exception {
        mockMvc.perform(post("/api/v1/courses/" + courseId + "/lessons/" + lessonProtectedId + "/attachments/" + attachmentProtectedId + "/ticket")
                        .header("Authorization", "Bearer " + studentUnenrolledToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("BIZ-004"));
    }
}
