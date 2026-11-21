package com.elsaidi.TalebSaidi.catalog.api;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.elsaidi.TalebSaidi.catalog.domain.CourseGradeLevel;
import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.enrollment.domain.Enrollment;
import com.elsaidi.TalebSaidi.enrollment.domain.EnrollmentSource;
import com.elsaidi.TalebSaidi.enrollment.domain.EnrollmentStatus;
import com.elsaidi.TalebSaidi.enrollment.infrastructure.EnrollmentRepository;
import com.elsaidi.TalebSaidi.identity.api.LoginRequest;
import com.elsaidi.TalebSaidi.identity.api.UserAccountView;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.GradeLevel;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.media.application.VideoPlaybackService;
import com.elsaidi.TalebSaidi.media.application.VideoProvider;
import com.elsaidi.TalebSaidi.teacherspace.api.CreateTeacherSpaceRequest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-End Integration Test Suite for MED-005 (Signed Playback Authorization):
 * Verifies the full access matrix (published/draft/rejected/archived/hidden, free preview vs enrolled/unenrolled/
 * suspended/expired, live single session, student 1-device binding & revocation, READY video gate, short TTL,
 * cryptographic token expiration, Cache-Control: no-store, and zero token logging).
 */
@SpringBootTest
@EnabledIf("isPostgres18Available")
@DisplayName("Signed Playback Authorization Access Matrix & Token Expiration Tests (MED-005)")
class SignedPlaybackAuthorizationApiIntegrationTest {

    private static Postgres18TestServer postgres;

    @Autowired private WebApplicationContext webApplicationContext;
    @Autowired private UserLifecycleService userLifecycleService;
    @Autowired private PasswordHashService passwordHashService;
    @Autowired private RateLimitStore rateLimitStore;
    @Autowired private EnrollmentRepository enrollmentRepository;
    @Autowired private JdbcClient jdbcClient;
    @Autowired private VideoProvider videoProvider;

    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

    private static boolean fixtureReady = false;
    private static String runId;
    private static final String PASS = "Playback#Pass2026";

    private static UUID teacherAId;
    private static String teacherAToken;
    private static String teacherBToken;

    private static UUID studentEnrolledId;
    private static String studentEnrolledToken;
    private static String studentUnenrolledToken;
    private static String studentSuspendedToken;
    private static String studentExpiredToken;

    private static UUID coursePublishedId;
    private static UUID courseDraftId;

    private static UUID lessonFreePreviewId;
    private static String previewProviderVideoId;

    private static UUID lessonProtectedId;
    private static String protectedProviderVideoId;

    private static UUID lessonDraftId;
    private static UUID lessonRejectedId;
    private static UUID lessonArchivedId;
    private static UUID lessonHiddenSectionId;
    private static UUID lessonProcessingVideoId;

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

            // 1. Admin & Teachers
            userLifecycleService.createAccount("010" + runId + "01", "pb-admin-" + runId + "@test.com", hash, "Admin", UserRole.SUPER_ADMIN, true);
            String adminToken = login("010" + runId + "01", PASS, null);

            UserAccountView tA = userLifecycleService.createAccount("010" + runId + "02", "pb-ta-" + runId + "@test.com", hash, "أ. طارق", UserRole.TEACHER, true);
            teacherAId = tA.id();
            teacherAToken = login("010" + runId + "02", PASS, null);

            UserAccountView tB = userLifecycleService.createAccount("010" + runId + "03", "pb-tb-" + runId + "@test.com", hash, "أ. كريم", UserRole.TEACHER, true);
            teacherBToken = login("010" + runId + "03", PASS, null);

            createTeacherSpace(adminToken, teacherAId, "أ. طارق فيزياء", "tarek-phys-" + runId, "فيزياء");
            createTeacherSpace(adminToken, tB.id(), "أ. كريم كيمياء", "karim-chem-" + runId, "كيمياء");

            // 2. Students
            UserAccountView sEnrolled = userLifecycleService.createStudentAccount("010" + runId + "04", "pb-s1-" + runId + "@test.com", hash, "طالب مشترك", GradeLevel.SEC_3, "المنيا", "01077771111", true);
            studentEnrolledId = sEnrolled.id();
            studentEnrolledToken = login("010" + runId + "04", PASS, null);

            userLifecycleService.createStudentAccount("010" + runId + "05", "pb-s2-" + runId + "@test.com", hash, "طالب غير مشترك", GradeLevel.SEC_3, "أسيوط", "01077772222", true);
            studentUnenrolledToken = login("010" + runId + "05", PASS, null);

            UserAccountView sSuspended = userLifecycleService.createStudentAccount("010" + runId + "06", "pb-s3-" + runId + "@test.com", hash, "طالب موقوف", GradeLevel.SEC_3, "سوهاج", "01077773333", true);
            studentSuspendedToken = login("010" + runId + "06", PASS, null);

            UserAccountView sExpired = userLifecycleService.createStudentAccount("010" + runId + "07", "pb-s4-" + runId + "@test.com", hash, "طالب منتهي", GradeLevel.SEC_3, "قنا", "01077774444", true);
            studentExpiredToken = login("010" + runId + "07", PASS, null);

            // 3. Courses & Sections
            coursePublishedId = createCourse(teacherAToken, "فيزياء الثالث الثانوي", "sec3-phys-" + runId);
            courseDraftId = createCourse(teacherAToken, "كورس مسودة", "sec3-draft-" + runId);

            UUID sectionVisibleId = createSection(teacherAToken, coursePublishedId, "الوحدة الأولى", false);
            UUID sectionHiddenId = createSection(teacherAToken, coursePublishedId, "وحدة مخفية", true);

            // 4. Video Assets & Lessons
            previewProviderVideoId = "mock-preview-" + runId;
            UUID vPreview = insertVideoAsset(teacherAId, previewProviderVideoId, "READY", 420);

            protectedProviderVideoId = "mock-protected-" + runId;
            UUID vProtected = insertVideoAsset(teacherAId, protectedProviderVideoId, "READY", 2400);

            UUID vArchived = insertVideoAsset(teacherAId, "mock-archived-" + runId, "READY", 600);
            UUID vHidden = insertVideoAsset(teacherAId, "mock-hidden-" + runId, "READY", 900);
            UUID vProcessingLater = insertVideoAsset(teacherAId, "mock-proc-" + runId, "READY", 1500);

            // Lesson 1: Published Free Preview
            lessonFreePreviewId = createLesson(teacherAToken, coursePublishedId, sectionVisibleId, "الدرس 1 - معاينة مجانية", 0, true, vPreview);
            approveAndPublishLesson(teacherAToken, coursePublishedId, lessonFreePreviewId);

            // Lesson 2: Published Protected
            lessonProtectedId = createLesson(teacherAToken, coursePublishedId, sectionVisibleId, "الدرس 2 - محمي", 1, false, vProtected);
            approveAndPublishLesson(teacherAToken, coursePublishedId, lessonProtectedId);

            // Lesson 3: Draft
            lessonDraftId = createLesson(teacherAToken, coursePublishedId, sectionVisibleId, "الدرس 3 - مسودة", 2, false, vProtected);

            // Lesson 4: Rejected
            lessonRejectedId = createLesson(teacherAToken, coursePublishedId, sectionVisibleId, "الدرس 4 - مرفوض", 3, false, vProtected);
            mockMvc.perform(post("/api/v1/teacher/courses/" + coursePublishedId + "/lessons/" + lessonRejectedId + "/submit")
                            .header("Authorization", "Bearer " + teacherAToken))
                    .andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/teacher/courses/" + coursePublishedId + "/lessons/" + lessonRejectedId + "/reject")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new ContentWorkflowActionRequest("يحتاج مراجعة"))))
                    .andExpect(status().isOk());

            // Lesson 5: Archived
            lessonArchivedId = createLesson(teacherAToken, coursePublishedId, sectionVisibleId, "الدرس 5 - مؤرشف", 4, false, vArchived);
            approveAndPublishLesson(teacherAToken, coursePublishedId, lessonArchivedId);
            mockMvc.perform(delete("/api/v1/teacher/courses/" + coursePublishedId + "/lessons/" + lessonArchivedId)
                            .header("Authorization", "Bearer " + teacherAToken))
                    .andExpect(status().isOk());

            // Lesson 6: Published inside HIDDEN section
            lessonHiddenSectionId = createLesson(teacherAToken, coursePublishedId, sectionHiddenId, "الدرس 6 - قسم مخفي", 0, false, vHidden);
            approveAndPublishLesson(teacherAToken, coursePublishedId, lessonHiddenSectionId);

            // Lesson 7: Published lesson whose video asset transitions to PROCESSING later (non-READY playback test)
            lessonProcessingVideoId = createLesson(teacherAToken, coursePublishedId, sectionVisibleId, "الدرس 7 - فيديو غير جاهز", 5, false, vProcessingLater);
            approveAndPublishLesson(teacherAToken, coursePublishedId, lessonProcessingVideoId);
            jdbcClient.sql("UPDATE video_assets SET status = 'PROCESSING' WHERE id = :id")
                    .param("id", vProcessingLater)
                    .update();

            // Publish Course 1
            mockMvc.perform(post("/api/v1/teacher/courses/" + coursePublishedId + "/submit")
                            .header("Authorization", "Bearer " + teacherAToken))
                    .andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/teacher/courses/" + coursePublishedId + "/approve")
                            .header("Authorization", "Bearer " + teacherAToken))
                    .andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/teacher/courses/" + coursePublishedId + "/publish")
                            .header("Authorization", "Bearer " + teacherAToken))
                    .andExpect(status().isOk());

            // 5. Enrollments
            enrollmentRepository.saveAndFlush(Enrollment.create(
                    studentEnrolledId, coursePublishedId, EnrollmentSource.CODE,
                    Instant.now().minus(1, ChronoUnit.DAYS), Instant.now().plus(30, ChronoUnit.DAYS)));

            Enrollment suspended = Enrollment.create(
                    sSuspended.id(), coursePublishedId, EnrollmentSource.CODE,
                    Instant.now().minus(5, ChronoUnit.DAYS), Instant.now().plus(30, ChronoUnit.DAYS));
            suspended.suspend();
            enrollmentRepository.saveAndFlush(suspended);

            enrollmentRepository.saveAndFlush(Enrollment.create(
                    sExpired.id(), coursePublishedId, EnrollmentSource.CODE,
                    Instant.now().minus(60, ChronoUnit.DAYS), Instant.now().minus(1, ChronoUnit.DAYS)));

            fixtureReady = true;
        }
    }

    @Nested
    @DisplayName("1. Access Matrix: Free Preview, Enrollment, Roles, and Cache/Log Security")
    class AccessMatrixTests {

        @Test
        @DisplayName("Guest can mint short-lived (30m) signed playback URL for free-preview lesson; URL expires at expiresAt")
        void guestCanPlayFreePreviewAndTokenExpires() throws Exception {
            MvcResult res = mockMvc.perform(post("/api/v1/courses/" + coursePublishedId + "/lessons/" + lessonFreePreviewId + "/playback"))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                    .andExpect(jsonPath("$.data.lessonId").value(lessonFreePreviewId.toString()))
                    .andExpect(jsonPath("$.data.freePreview").value(true))
                    .andExpect(jsonPath("$.data.durationSec").value(420))
                    .andExpect(jsonPath("$.data.providerVideoId").doesNotExist())
                    .andReturn();

            JsonNode data = objectMapper.readTree(res.getResponse().getContentAsString()).path("data");
            String hlsUrl = data.path("hlsUrl").asText();
            Instant expiresAt = Instant.parse(data.path("expiresAt").asText());
            long ttlSeconds = data.path("ttlSeconds").asLong();

            assertThat(hlsUrl).contains("/playlist.m3u8");
            assertThat(ttlSeconds).isBetween(1700L, 1850L); // ~30 min short TTL for free preview

            // Verify cryptographic validity before expiry and rejection at/after expiry
            assertThat(videoProvider.verifyPlaybackUrl(hlsUrl, previewProviderVideoId, Instant.now())).isTrue();
            assertThat(videoProvider.verifyPlaybackUrl(hlsUrl, previewProviderVideoId, expiresAt)).isFalse();
            assertThat(videoProvider.verifyPlaybackUrl(hlsUrl, previewProviderVideoId, expiresAt.plusSeconds(10))).isFalse();
            // Cannot reuse preview URL on protected video
            assertThat(videoProvider.verifyPlaybackUrl(hlsUrl, protectedProviderVideoId, Instant.now())).isFalse();
        }

        @Test
        @DisplayName("Guest cannot mint playback URL for protected lesson (401 SEC-001)")
        void guestCannotPlayProtectedLesson() throws Exception {
            mockMvc.perform(post("/api/v1/courses/" + coursePublishedId + "/lessons/" + lessonProtectedId + "/playback"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("SEC-001"));
        }

        @Test
        @DisplayName("Unenrolled student can play free preview (200) but is blocked from protected lesson (403 BIZ-004)")
        void unenrolledStudentAccessMatrix() throws Exception {
            mockMvc.perform(post("/api/v1/student/courses/" + coursePublishedId + "/lessons/" + lessonFreePreviewId + "/playback")
                            .header("Authorization", "Bearer " + studentUnenrolledToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.freePreview").value(true));

            mockMvc.perform(post("/api/v1/student/courses/" + coursePublishedId + "/lessons/" + lessonProtectedId + "/playback")
                            .header("Authorization", "Bearer " + studentUnenrolledToken))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("BIZ-004"));
        }

        @Test
        @DisplayName("Enrolled student receives valid signed playback URL with no-store header and ZERO token logging")
        void enrolledStudentReceivesSignedPlaybackWithoutLoggingToken() throws Exception {
            Logger mediaLogger = (Logger) LoggerFactory.getLogger(VideoPlaybackService.class);
            ListAppender<ILoggingEvent> appender = new ListAppender<>();
            appender.start();
            mediaLogger.addAppender(appender);

            try {
                MvcResult res = mockMvc.perform(post("/api/v1/student/courses/" + coursePublishedId + "/lessons/" + lessonProtectedId + "/playback")
                                .header("Authorization", "Bearer " + studentEnrolledToken))
                        .andExpect(status().isOk())
                        .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                        .andExpect(jsonPath("$.data.lessonId").value(lessonProtectedId.toString()))
                        .andExpect(jsonPath("$.data.freePreview").value(false))
                        .andExpect(jsonPath("$.data.durationSec").value(2400))
                        .andReturn();

                JsonNode data = objectMapper.readTree(res.getResponse().getContentAsString()).path("data");
                String hlsUrl = data.path("hlsUrl").asText();
                Instant expiresAt = Instant.parse(data.path("expiresAt").asText());

                assertThat(videoProvider.verifyPlaybackUrl(hlsUrl, protectedProviderVideoId, Instant.now())).isTrue();
                assertThat(videoProvider.verifyPlaybackUrl(hlsUrl, protectedProviderVideoId, expiresAt.plusSeconds(1))).isFalse();

                // Verify token / signed URL is NEVER logged
                assertThat(appender.list).isNotEmpty();
                for (ILoggingEvent event : appender.list) {
                    assertThat(event.getFormattedMessage())
                            .doesNotContain(hlsUrl)
                            .doesNotContain("token=");
                }
            } finally {
                mediaLogger.detachAppender(appender);
            }
        }

        @Test
        @DisplayName("Suspended and Expired enrollment students are blocked from protected playback (403 BIZ-004)")
        void suspendedAndExpiredStudentsBlocked() throws Exception {
            mockMvc.perform(post("/api/v1/student/courses/" + coursePublishedId + "/lessons/" + lessonProtectedId + "/playback")
                            .header("Authorization", "Bearer " + studentSuspendedToken))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("BIZ-004"));

            mockMvc.perform(post("/api/v1/student/courses/" + coursePublishedId + "/lessons/" + lessonProtectedId + "/playback")
                            .header("Authorization", "Bearer " + studentExpiredToken))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("BIZ-004"));
        }

        @Test
        @DisplayName("Owning Teacher A can play own published lesson (200); Teacher B is denied (403 BIZ-004)")
        void teacherOwnershipAccess() throws Exception {
            mockMvc.perform(post("/api/v1/courses/" + coursePublishedId + "/lessons/" + lessonProtectedId + "/playback")
                            .header("Authorization", "Bearer " + teacherAToken))
                    .andExpect(status().isOk());

            mockMvc.perform(post("/api/v1/courses/" + coursePublishedId + "/lessons/" + lessonProtectedId + "/playback")
                            .header("Authorization", "Bearer " + teacherBToken))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("BIZ-004"));
        }
    }

    @Nested
    @DisplayName("2. BR-01 Direct-ID Negative Guards & Video Readiness Gate")
    class PublishingAndReadinessTests {

        @Test
        @DisplayName("Enrolled student cannot play DRAFT, REJECTED, ARCHIVED, or HIDDEN-section lessons (404 CAT-010)")
        void unpublishedLessonsReturn404() throws Exception {
            for (UUID forbiddenLessonId : new UUID[]{lessonDraftId, lessonRejectedId, lessonArchivedId, lessonHiddenSectionId}) {
                mockMvc.perform(post("/api/v1/student/courses/" + coursePublishedId + "/lessons/" + forbiddenLessonId + "/playback")
                                .header("Authorization", "Bearer " + studentEnrolledToken))
                        .andExpect(status().isNotFound())
                        .andExpect(jsonPath("$.code").value("CAT-010"));
            }
        }

        @Test
        @DisplayName("Playback against DRAFT course returns 404 CAT-001")
        void draftCourseReturns404() throws Exception {
            mockMvc.perform(post("/api/v1/student/courses/" + courseDraftId + "/lessons/" + lessonProtectedId + "/playback")
                            .header("Authorization", "Bearer " + studentEnrolledToken))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("CAT-001"));
        }

        @Test
        @DisplayName("Lesson with non-READY video asset returns 409 MED-005 VIDEO_PLAYBACK_NOT_READY")
        void nonReadyVideoReturns409() throws Exception {
            mockMvc.perform(post("/api/v1/student/courses/" + coursePublishedId + "/lessons/" + lessonProcessingVideoId + "/playback")
                            .header("Authorization", "Bearer " + studentEnrolledToken))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("MED-005"));
        }
    }

    @Nested
    @DisplayName("3. Live Session Invalidation (BR-04) & Device Binding Enforcement (D-021)")
    class SessionAndDeviceBindingTests {

        @Test
        @DisplayName("Session replacement immediately invalidates old JWT for playback (401)")
        void replacedSessionRejectedForPlayback() throws Exception {
            String phone = "010" + runId + "08";
            UserAccountView s = userLifecycleService.createStudentAccount(
                    phone, "pb-sess-" + runId + "@test.com", passwordHashService.hash(PASS),
                    "طالب جلسة", GradeLevel.SEC_3, "أسوان", null, true);
            enrollmentRepository.saveAndFlush(Enrollment.create(
                    s.id(), coursePublishedId, EnrollmentSource.CODE,
                    Instant.now().minus(1, ChronoUnit.DAYS), Instant.now().plus(30, ChronoUnit.DAYS)));

            String firstSessionToken = login(phone, PASS, null);
            mockMvc.perform(post("/api/v1/student/courses/" + coursePublishedId + "/lessons/" + lessonProtectedId + "/playback")
                            .header("Authorization", "Bearer " + firstSessionToken))
                    .andExpect(status().isOk());

            // Second login replaces active_session_id (BR-04 / D-013)
            String secondSessionToken = login(phone, PASS, null);

            // First session JWT is immediately rejected
            mockMvc.perform(post("/api/v1/student/courses/" + coursePublishedId + "/lessons/" + lessonProtectedId + "/playback")
                            .header("Authorization", "Bearer " + firstSessionToken))
                    .andExpect(status().isUnauthorized());

            // Second session JWT succeeds
            mockMvc.perform(post("/api/v1/student/courses/" + coursePublishedId + "/lessons/" + lessonProtectedId + "/playback")
                            .header("Authorization", "Bearer " + secondSessionToken))
                    .andExpect(status().isOk());
        }

        @Test
        @DisplayName("Bound student device: matching fingerprint succeeds (200), missing/mismatched blocked (403 SEC-008), revoked blocked (403 SEC-009)")
        void deviceBindingAndRevocationEnforced() throws Exception {
            String phone = "010" + runId + "09";
            String boundFingerprint = "samsung-a54-fp-" + runId;
            UserAccountView s = userLifecycleService.createStudentAccount(
                    phone, "pb-dev-" + runId + "@test.com", passwordHashService.hash(PASS),
                    "طالب جهاز مقيد", GradeLevel.SEC_3, "الأقصر", null, true);
            enrollmentRepository.saveAndFlush(Enrollment.create(
                    s.id(), coursePublishedId, EnrollmentSource.CODE,
                    Instant.now().minus(1, ChronoUnit.DAYS), Instant.now().plus(30, ChronoUnit.DAYS)));

            String jwt = login(phone, PASS, boundFingerprint);

            // 1. Matching device fingerprint -> 200 OK
            mockMvc.perform(post("/api/v1/student/courses/" + coursePublishedId + "/lessons/" + lessonProtectedId + "/playback")
                            .header("Authorization", "Bearer " + jwt)
                            .header("X-Device-Fingerprint", boundFingerprint))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.hlsUrl").isNotEmpty());

            // 2. Omitting device fingerprint header while device is bound -> 403 SEC-008
            mockMvc.perform(post("/api/v1/student/courses/" + coursePublishedId + "/lessons/" + lessonProtectedId + "/playback")
                            .header("Authorization", "Bearer " + jwt))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("SEC-008"));

            // 3. Replaying JWT from a different device fingerprint -> 403 SEC-008
            mockMvc.perform(post("/api/v1/student/courses/" + coursePublishedId + "/lessons/" + lessonProtectedId + "/playback")
                            .header("Authorization", "Bearer " + jwt)
                            .header("X-Device-Fingerprint", "stolen-second-device-fp"))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("SEC-008"));

            // 4. Device revoked in DB -> 403 SEC-009
            jdbcClient.sql("UPDATE devices SET status = 'REVOKED' WHERE user_id = :uid")
                    .param("uid", s.id())
                    .update();

            mockMvc.perform(post("/api/v1/student/courses/" + coursePublishedId + "/lessons/" + lessonProtectedId + "/playback")
                            .header("Authorization", "Bearer " + jwt)
                            .header("X-Device-Fingerprint", boundFingerprint))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("SEC-009"));
        }
    }

    // ==================== Helper Methods ====================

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
        UUID sectionId = UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/id").asText());
        if (hidden) {
            mockMvc.perform(patch("/api/v1/teacher/courses/" + courseId + "/sections/" + sectionId + "/hide")
                            .header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk());
        }
        return sectionId;
    }

    private UUID createLesson(String token, UUID courseId, UUID sectionId, String title, int sortOrder, boolean isPreview, UUID videoAssetId) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/sections/" + sectionId + "/lessons")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateLessonRequest(
                                title, "وصف", sortOrder, isPreview, 5, videoAssetId))))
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
}
