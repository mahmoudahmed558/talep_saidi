package com.elsaidi.TalebSaidi.learning.api;

import com.elsaidi.TalebSaidi.catalog.api.CreateCourseRequest;
import com.elsaidi.TalebSaidi.catalog.api.CreateLessonAttachmentRequest;
import com.elsaidi.TalebSaidi.catalog.api.CreateLessonRequest;
import com.elsaidi.TalebSaidi.catalog.api.CreateSectionRequest;
import com.elsaidi.TalebSaidi.catalog.domain.CourseGradeLevel;
import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.enrollment.api.EnrollmentActionRequest;
import com.elsaidi.TalebSaidi.enrollment.api.ManualEnrollRequest;
import com.elsaidi.TalebSaidi.enrollment.domain.Enrollment;
import com.elsaidi.TalebSaidi.enrollment.domain.EnrollmentSource;
import com.elsaidi.TalebSaidi.enrollment.infrastructure.EnrollmentRepository;
import com.elsaidi.TalebSaidi.identity.api.LoginRequest;
import com.elsaidi.TalebSaidi.identity.api.UserAccountView;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.GradeLevel;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.media.application.ActiveMediaSessionRegistry;
import com.elsaidi.TalebSaidi.media.application.VideoProvider;
import com.elsaidi.TalebSaidi.media.domain.VideoAsset;
import com.elsaidi.TalebSaidi.media.infrastructure.persistence.VideoAssetRepository;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@EnabledIf("isPostgres18Available")
@DisplayName("LRN-004: Post-Revocation Access Prevention & Live Media Session Termination E2E Tests")
class PostRevocationAccessEnforcementIntegrationTest {

    private static Postgres18TestServer postgres;

    @Autowired private WebApplicationContext webApplicationContext;
    @Autowired private UserLifecycleService userLifecycleService;
    @Autowired private PasswordHashService passwordHashService;
    @Autowired private RateLimitStore rateLimitStore;
    @Autowired private EnrollmentRepository enrollmentRepository;
    @Autowired private VideoAssetRepository videoAssetRepository;
    @Autowired private ActiveMediaSessionRegistry activeMediaSessionRegistry;
    @Autowired private VideoProvider videoProvider;

    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

    private static boolean fixtureReady = false;
    private static UUID teacherId;
    private static String teacherToken;
    private static UUID courseId;
    private static UUID lessonId;
    private static UUID attachmentId;
    private static String providerVideoId;

    private static UUID studentRevokeId;
    private static String studentRevokeToken;

    private static UUID studentSuspendId;
    private static String studentSuspendToken;

    private static UUID studentExpiringSoonId;
    private static String studentExpiringSoonToken;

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
            String pass = "Lrn004#Test2026";
            String hash = passwordHashService.hash(pass);
            String runId = String.format(java.util.Locale.ROOT, "%06d", Math.abs(UUID.randomUUID().hashCode() % 900000) + 100000);

            userLifecycleService.createAccount("010" + runId + "01", "lrn4-admin" + runId + "@test.com", hash, "Super Admin", UserRole.SUPER_ADMIN, true);
            String adminToken = loginAndGetToken("010" + runId + "01", pass);

            UserAccountView teacher = userLifecycleService.createAccount("010" + runId + "02", "lrn4-t" + runId + "@test.com", hash, "الأستاذ محمود", UserRole.TEACHER, true);
            teacherId = teacher.id();
            teacherToken = loginAndGetToken("010" + runId + "02", pass);

            mockMvc.perform(post("/api/v1/admin/teachers")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                    teacherId, "مستر محمود فيزياء", "mahmoud-phys-" + runId, "فيزياء", "نبذة", 5000, 10))))
                    .andExpect(status().isCreated());

            // Create 3 students
            UserAccountView s1 = userLifecycleService.createStudentAccount("010" + runId + "11", "lrn4-s1" + runId + "@test.com", hash, "طالب الإلغاء", GradeLevel.SEC_3, "أسيوط", "01055551111", true);
            studentRevokeId = s1.id();
            studentRevokeToken = loginAndGetToken("010" + runId + "11", pass);

            UserAccountView s2 = userLifecycleService.createStudentAccount("010" + runId + "12", "lrn4-s2" + runId + "@test.com", hash, "طالب التعليق", GradeLevel.SEC_3, "سوهاج", "01055552222", true);
            studentSuspendId = s2.id();
            studentSuspendToken = loginAndGetToken("010" + runId + "12", pass);

            UserAccountView s3 = userLifecycleService.createStudentAccount("010" + runId + "13", "lrn4-s3" + runId + "@test.com", hash, "طالب الانتهاء القريب", GradeLevel.SEC_3, "قنا", "01055553333", true);
            studentExpiringSoonId = s3.id();
            studentExpiringSoonToken = loginAndGetToken("010" + runId + "13", pass);

            // Create Course -> Section -> READY Video Lesson + PDF Attachment -> Publish all
            MvcResult courseRes = mockMvc.perform(post("/api/v1/teacher/courses")
                            .header("Authorization", "Bearer " + teacherToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateCourseRequest(
                                    "فيزياء حديثة متقدمة", "modern-phys-lrn004", "شرح الفيزياء الحديثة", CourseGradeLevel.SEC_3, "covers/mp.jpg", 22000, "EGP"))))
                    .andExpect(status().isCreated())
                    .andReturn();
            courseId = UUID.fromString(objectMapper.readTree(courseRes.getResponse().getContentAsString()).path("data").path("id").asText());

            MvcResult secRes = mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/sections")
                            .header("Authorization", "Bearer " + teacherToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateSectionRequest("الفصل الأول", 0))))
                    .andExpect(status().isCreated())
                    .andReturn();
            UUID sectionId = UUID.fromString(objectMapper.readTree(secRes.getResponse().getContentAsString()).path("data").path("id").asText());

            providerVideoId = "mock-vid-lrn004-" + runId;
            VideoAsset videoAsset = VideoAsset.createPendingUpload(
                    UUID.randomUUID(), teacherId, "mock", providerVideoId, "الفصل الأول", teacherId);
            videoAsset.markReady(1500);
            videoAsset = videoAssetRepository.saveAndFlush(videoAsset);

            MvcResult lessonRes = mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/sections/" + sectionId + "/lessons")
                            .header("Authorization", "Bearer " + teacherToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateLessonRequest(
                                    "الظاهرة الكهروضوئية", "شرح تفصيلي", 0, false, 10, videoAsset.getId()))))
                    .andExpect(status().isCreated())
                    .andReturn();
            lessonId = UUID.fromString(objectMapper.readTree(lessonRes.getResponse().getContentAsString()).path("data").path("id").asText());

            MvcResult attRes = mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/lessons/" + lessonId + "/attachments")
                            .header("Authorization", "Bearer " + teacherToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateLessonAttachmentRequest(
                                    "lessons/lrn004/photoelectric.pdf", "ملخص_الكهروضوئية.pdf", "application/pdf", 20480L))))
                    .andExpect(status().isCreated())
                    .andReturn();
            attachmentId = UUID.fromString(objectMapper.readTree(attRes.getResponse().getContentAsString()).path("data").path("id").asText());

            mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/lessons/" + lessonId + "/submit").header("Authorization", "Bearer " + teacherToken)).andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/lessons/" + lessonId + "/approve").header("Authorization", "Bearer " + teacherToken)).andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/lessons/" + lessonId + "/publish").header("Authorization", "Bearer " + teacherToken)).andExpect(status().isOk());

            mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/submit").header("Authorization", "Bearer " + teacherToken)).andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/approve").header("Authorization", "Bearer " + teacherToken)).andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/publish").header("Authorization", "Bearer " + teacherToken)).andExpect(status().isOk());

            // Seed enrollments
            enrollmentRepository.saveAndFlush(Enrollment.createOpenEnded(studentRevokeId, courseId, EnrollmentSource.CODE));
            enrollmentRepository.saveAndFlush(Enrollment.createOpenEnded(studentSuspendId, courseId, EnrollmentSource.CODE));
            enrollmentRepository.saveAndFlush(Enrollment.create(
                    studentExpiringSoonId,
                    courseId,
                    EnrollmentSource.MANUAL,
                    Instant.now().minus(1, ChronoUnit.HOURS),
                    Instant.now().plus(2, ChronoUnit.MINUTES)));

            fixtureReady = true;
        }
    }

    @Test
    @DisplayName("LRN-004 E2E: Revoking enrollment AFTER student opens lesson page immediately blocks new links, pre-issued PDF links, active mock HLS URL, watermark, and heartbeat")
    void revokeAfterOpeningLessonPageBlocksAllAccessImmediately() throws Exception {
        // 1. Student opens the lesson page and obtains playback URL, watermark, PDF ticket, and sends heartbeat
        mockMvc.perform(get("/api/v1/student/courses/" + courseId + "/lessons/" + lessonId)
                        .header("Authorization", "Bearer " + studentRevokeToken))
                .andExpect(status().isOk());

        MvcResult playbackRes = mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/lessons/" + lessonId + "/playback")
                        .header("Authorization", "Bearer " + studentRevokeToken))
                .andExpect(status().isOk())
                .andReturn();
        String preRevocationHlsUrl = objectMapper.readTree(playbackRes.getResponse().getContentAsString())
                .path("data").path("hlsUrl").asText();
        assertThat(videoProvider.verifyPlaybackUrl(preRevocationHlsUrl, providerVideoId, Instant.now())).isTrue();
        assertThat(activeMediaSessionRegistry.getLocalActiveSessionCount(studentRevokeId, courseId)).isEqualTo(1);

        mockMvc.perform(get("/api/v1/student/courses/" + courseId + "/lessons/" + lessonId + "/watermark")
                        .header("Authorization", "Bearer " + studentRevokeToken))
                .andExpect(status().isOk());

        MvcResult ticketRes = mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/lessons/" + lessonId + "/attachments/" + attachmentId + "/ticket")
                        .header("Authorization", "Bearer " + studentRevokeToken))
                .andExpect(status().isOk())
                .andReturn();
        String preRevocationPdfUrl = objectMapper.readTree(ticketRes.getResponse().getContentAsString())
                .path("data").path("downloadUrl").asText();

        // Confirm pre-revocation PDF download works BEFORE revoke
        MvcResult pdfBefore = mockMvc.perform(get(preRevocationPdfUrl))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(new String(pdfBefore.getResponse().getContentAsByteArray(), 0, 5)).isEqualTo("%PDF-");

        mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/lessons/" + lessonId + "/heartbeat")
                        .header("Authorization", "Bearer " + studentRevokeToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LessonHeartbeatRequest(30, 30, true, Instant.now()))))
                .andExpect(status().isOk());

        // 2. Teacher REVOKES the enrollment while the student's lesson tab is still open!
        mockMvc.perform(patch("/api/v1/teacher/courses/" + courseId + "/enrollments/students/" + studentRevokeId + "/revoke")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new EnrollmentActionRequest("إيقاف فوري بسبب مشاركة الروابط"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("REVOKED"));

        // 3. Verify immediate cache invalidation & provider-side active session revocation
        assertThat(activeMediaSessionRegistry.getLocalActiveSessionCount(studentRevokeId, courseId)).isZero();
        assertThat(videoProvider.verifyPlaybackUrl(preRevocationHlsUrl, providerVideoId, Instant.now())).isFalse();

        // 4. Verify NO new playback link, NO new attachment ticket, NO pre-issued PDF reuse, NO lesson/watermark/heartbeat!
        mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/lessons/" + lessonId + "/playback")
                        .header("Authorization", "Bearer " + studentRevokeToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("BIZ-004"));

        mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/lessons/" + lessonId + "/attachments/" + attachmentId + "/ticket")
                        .header("Authorization", "Bearer " + studentRevokeToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("BIZ-004"));

        // CRITICAL LRN-004 PROOF: Pre-issued still-unexpired PDF link is IMMEDIATELY rejected!
        mockMvc.perform(get(preRevocationPdfUrl))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("BIZ-004"));

        mockMvc.perform(get("/api/v1/student/courses/" + courseId + "/lessons/" + lessonId)
                        .header("Authorization", "Bearer " + studentRevokeToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("BIZ-004"));

        mockMvc.perform(get("/api/v1/student/courses/" + courseId + "/lessons/" + lessonId + "/watermark")
                        .header("Authorization", "Bearer " + studentRevokeToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("BIZ-004"));

        mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/lessons/" + lessonId + "/heartbeat")
                        .header("Authorization", "Bearer " + studentRevokeToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LessonHeartbeatRequest(60, 30, false, Instant.now()))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("BIZ-004"));

        // Syllabus reflects locked state immediately (no stale cache)
        mockMvc.perform(get("/api/v1/courses/" + courseId + "/syllabus")
                        .header("Authorization", "Bearer " + studentRevokeToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.enrolled").value(false))
                .andExpect(jsonPath("$.data.sections[0].lessons[0].locked").value(true));
    }

    @Test
    @DisplayName("LRN-004: Suspending enrollment blocks pre-issued PDF & active HLS session, and reactivation restores new link issuance")
    void suspendBlocksPreIssuedLinksAndReactivateRestoresCleanAccess() throws Exception {
        MvcResult playbackRes = mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/lessons/" + lessonId + "/playback")
                        .header("Authorization", "Bearer " + studentSuspendToken))
                .andExpect(status().isOk())
                .andReturn();
        String oldHlsUrl = objectMapper.readTree(playbackRes.getResponse().getContentAsString())
                .path("data").path("hlsUrl").asText();

        MvcResult ticketRes = mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/lessons/" + lessonId + "/attachments/" + attachmentId + "/ticket")
                        .header("Authorization", "Bearer " + studentSuspendToken))
                .andExpect(status().isOk())
                .andReturn();
        String oldPdfUrl = objectMapper.readTree(ticketRes.getResponse().getContentAsString())
                .path("data").path("downloadUrl").asText();

        // Suspend
        mockMvc.perform(patch("/api/v1/teacher/courses/" + courseId + "/enrollments/students/" + studentSuspendId + "/suspend")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new EnrollmentActionRequest("مراجعة مؤقتة"))))
                .andExpect(status().isOk());

        // Pre-issued HLS URL & PDF URL are both immediately invalidated
        assertThat(videoProvider.verifyPlaybackUrl(oldHlsUrl, providerVideoId, Instant.now())).isFalse();
        mockMvc.perform(get(oldPdfUrl))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("BIZ-004"));

        // Reactivate -> student can mint fresh links again!
        mockMvc.perform(patch("/api/v1/teacher/courses/" + courseId + "/enrollments/students/" + studentSuspendId + "/reactivate")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new EnrollmentActionRequest("تمت المراجعة"))))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/lessons/" + lessonId + "/playback")
                        .header("Authorization", "Bearer " + studentSuspendToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.hlsUrl").isString());
    }

    @Test
    @DisplayName("LRN-004: Playback URL and attachment ticket TTLs are strictly clamped to remaining enrollment expiration (no long tokens)")
    void signedLinksNeverOutliveEnrollmentExpiration() throws Exception {
        // Student's enrollment expires in ~2 minutes -> both playback URL and PDF ticket must be <= 125 seconds (NEVER 180m or 300s!)
        MvcResult playbackRes = mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/lessons/" + lessonId + "/playback")
                        .header("Authorization", "Bearer " + studentExpiringSoonToken))
                .andExpect(status().isOk())
                .andReturn();
        long playbackTtl = objectMapper.readTree(playbackRes.getResponse().getContentAsString())
                .path("data").path("ttlSeconds").asLong();
        assertThat(playbackTtl).isGreaterThan(0L).isLessThanOrEqualTo(125L);

        MvcResult ticketRes = mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/lessons/" + lessonId + "/attachments/" + attachmentId + "/ticket")
                        .header("Authorization", "Bearer " + studentExpiringSoonToken))
                .andExpect(status().isOk())
                .andReturn();
        long ticketTtl = objectMapper.readTree(ticketRes.getResponse().getContentAsString())
                .path("data").path("ttlSeconds").asLong();
        assertThat(ticketTtl).isGreaterThan(0L).isLessThanOrEqualTo(125L);
    }

    private String loginAndGetToken(String phone, String password) throws Exception {
        MvcResult loginRes = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(phone, password))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(loginRes.getResponse().getContentAsString())
                .at("/data/accessToken/accessToken").asText();
    }
}
