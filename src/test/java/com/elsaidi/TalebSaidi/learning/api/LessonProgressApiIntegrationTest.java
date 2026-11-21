package com.elsaidi.TalebSaidi.learning.api;

import com.elsaidi.TalebSaidi.catalog.api.CreateCourseRequest;
import com.elsaidi.TalebSaidi.catalog.api.CreateLessonRequest;
import com.elsaidi.TalebSaidi.catalog.api.CreateSectionRequest;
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
import com.elsaidi.TalebSaidi.learning.application.LessonProgressService;
import com.elsaidi.TalebSaidi.teacherspace.api.CreateTeacherSpaceRequest;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-End PostgreSQL 18 Integration & Concurrency Tests for LRN-001 (Lesson Progress):
 * - NOT_STARTED -> IN_PROGRESS -> COMPLETED (60% rule D-009) transitions and resume position persistence.
 * - Single-source-of-truth course progress dashboard (excludes draft/hidden lessons).
 * - BR-01 / ENR-001 access boundaries.
 * - Concurrent progress updates on the same (student_id, lesson_id) with zero PK collisions and zero lost updates.
 */
@SpringBootTest
@EnabledIf("isPostgres18Available")
@DisplayName("Lesson Progress Transitions, Resume, Course Summary & Concurrency Tests (LRN-001)")
class LessonProgressApiIntegrationTest {

    private static Postgres18TestServer postgres;

    @Autowired private WebApplicationContext webApplicationContext;
    @Autowired private UserLifecycleService userLifecycleService;
    @Autowired private PasswordHashService passwordHashService;
    @Autowired private RateLimitStore rateLimitStore;
    @Autowired private EnrollmentRepository enrollmentRepository;
    @Autowired private LessonProgressService lessonProgressService;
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
    @DisplayName("LRN-001: Transitions, resume position, single-source-of-truth course progress, BR-01/enrollment gating, and concurrent upsert")
    void fullLessonProgressLifecycleAndConcurrency() throws Exception {
        String runId = String.format(Locale.ROOT, "%06d", Math.abs(UUID.randomUUID().hashCode() % 900000) + 100000);
        String pass = "Learn#Pass2026";
        String hash = passwordHashService.hash(pass);

        userLifecycleService.createAccount("015" + runId + "01", "lrn-adm-" + runId + "@test.com", hash, "Admin", UserRole.SUPER_ADMIN, true);
        String adminToken = login("015" + runId + "01", pass);

        UserAccountView teacher = userLifecycleService.createAccount("015" + runId + "02", "lrn-t-" + runId + "@test.com", hash, "أ. هاني", UserRole.TEACHER, true);
        String teacherToken = login("015" + runId + "02", pass);
        createTeacherSpace(adminToken, teacher.id(), "أ. هاني أحياء", "hany-bio-" + runId, "أحياء");

        UserAccountView sEnrolled = userLifecycleService.createStudentAccount("015" + runId + "03", "lrn-s1-" + runId + "@test.com", hash, "طالب مشترك", GradeLevel.SEC_3, "المنيا", null, true);
        String enrolledToken = login("015" + runId + "03", pass);

        userLifecycleService.createStudentAccount("015" + runId + "04", "lrn-s2-" + runId + "@test.com", hash, "طالب غير مشترك", GradeLevel.SEC_3, "أسيوط", null, true);
        String unenrolledToken = login("015" + runId + "04", pass);

        UUID courseId = createCourse(teacherToken, "أحياء الصف الثالث", "bio-sec3-" + runId);
        UUID sectionId = createSection(teacherToken, courseId, "الفصل الأول");

        UUID v1 = insertReadyVideo(teacher.id(), "lrn-v1-" + runId, 1000);
        UUID v2 = insertReadyVideo(teacher.id(), "lrn-v2-" + runId, 600);

        UUID lesson1PreviewId = createAndPublishLesson(teacherToken, courseId, sectionId, "الدرس 1 - معاينة", 0, true, v1);
        UUID lesson2ProtectedId = createAndPublishLesson(teacherToken, courseId, sectionId, "الدرس 2 - محمي", 1, false, v2);
        UUID lesson3DraftId = createDraftLesson(teacherToken, courseId, sectionId, "الدرس 3 - مسودة", 2, false, v2);

        publishCourse(teacherToken, courseId);

        enrollmentRepository.saveAndFlush(Enrollment.create(
                sEnrolled.id(), courseId, EnrollmentSource.CODE,
                Instant.now().minus(1, ChronoUnit.DAYS), Instant.now().plus(30, ChronoUnit.DAYS)));

        // 1. Initial GET returns NOT_STARTED (0%)
        mockMvc.perform(get("/api/v1/student/courses/" + courseId + "/lessons/" + lesson1PreviewId + "/progress")
                        .header("Authorization", "Bearer " + enrolledToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("NOT_STARTED"))
                .andExpect(jsonPath("$.data.lastPositionSec").value(0))
                .andExpect(jsonPath("$.data.watchedSec").value(0))
                .andExpect(jsonPath("$.data.completionPercent").value(0));

        // 2. Partial viewing -> IN_PROGRESS + saved resume position
        mockMvc.perform(put("/api/v1/student/courses/" + courseId + "/lessons/" + lesson1PreviewId + "/progress")
                        .header("Authorization", "Bearer " + enrolledToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateLessonProgressRequest(250, 250))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.data.lastPositionSec").value(250))
                .andExpect(jsonPath("$.data.watchedSec").value(250))
                .andExpect(jsonPath("$.data.completionPercent").value(25))
                .andExpect(jsonPath("$.data.completedAt").doesNotExist());

        // Resume GET confirms last_position_sec = 250 and lastActivityAt present
        mockMvc.perform(get("/api/v1/student/courses/" + courseId + "/lessons/" + lesson1PreviewId + "/progress")
                        .header("Authorization", "Bearer " + enrolledToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.data.lastPositionSec").value(250))
                .andExpect(jsonPath("$.data.lastActivityAt").isNotEmpty());

        // 3. Reaching 60% (250 + 350 = 600 / 1000) -> COMPLETED
        mockMvc.perform(put("/api/v1/student/courses/" + courseId + "/lessons/" + lesson1PreviewId + "/progress")
                        .header("Authorization", "Bearer " + enrolledToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateLessonProgressRequest(650, 350))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("COMPLETED"))
                .andExpect(jsonPath("$.data.watchedSec").value(600))
                .andExpect(jsonPath("$.data.completionPercent").value(60))
                .andExpect(jsonPath("$.data.completedAt").isNotEmpty());

        // 4. Concurrent updates on lesson2 (5 threads x 30s = 150s) -> ZERO PK collisions, exact 150s accumulated!
        int threads = 5;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);
        List<Throwable> errors = Collections.synchronizedList(new ArrayList<>());

        for (int i = 0; i < threads; i++) {
            final int pos = 100 + i * 20;
            pool.submit(() -> {
                ready.countDown();
                try {
                    start.await(5, TimeUnit.SECONDS);
                    lessonProgressService.recordProgress(
                            sEnrolled.id(), courseId, lesson2ProtectedId, new UpdateLessonProgressRequest(pos, 30));
                } catch (Throwable t) {
                    errors.add(t);
                } finally {
                    done.countDown();
                }
            });
        }
        assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
        start.countDown();
        assertThat(done.await(20, TimeUnit.SECONDS)).isTrue();
        pool.shutdownNow();

        assertThat(errors).isEmpty();
        Integer rowCount = jdbcClient.sql("SELECT COUNT(*) FROM lesson_progress WHERE student_id = :sid AND lesson_id = :lid")
                .param("sid", sEnrolled.id())
                .param("lid", lesson2ProtectedId)
                .query(Integer.class)
                .single();
        assertThat(rowCount).isEqualTo(1);

        // 5. Course progress dashboard reads single source of truth (excludes draft lesson3!)
        mockMvc.perform(get("/api/v1/student/courses/" + courseId + "/progress")
                        .header("Authorization", "Bearer " + enrolledToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalLessons").value(2))
                .andExpect(jsonPath("$.data.completedLessons").value(1))
                .andExpect(jsonPath("$.data.inProgressLessons").value(1))
                .andExpect(jsonPath("$.data.notStartedLessons").value(0))
                .andExpect(jsonPath("$.data.courseCompletionPercent").value(50))
                .andExpect(jsonPath("$.data.resumeLessonId").value(lesson2ProtectedId.toString()))
                .andExpect(jsonPath("$.data.lessons[1].watchedSec").value(150));

        // 6. BR-01 & Enrollment gating: draft lesson returns 404; unenrolled blocked from protected lesson & course progress (403)
        mockMvc.perform(put("/api/v1/student/courses/" + courseId + "/lessons/" + lesson3DraftId + "/progress")
                        .header("Authorization", "Bearer " + enrolledToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateLessonProgressRequest(10, 10))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CAT-010"));

        mockMvc.perform(put("/api/v1/student/courses/" + courseId + "/lessons/" + lesson2ProtectedId + "/progress")
                        .header("Authorization", "Bearer " + unenrolledToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateLessonProgressRequest(10, 10))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("BIZ-004"));

        mockMvc.perform(get("/api/v1/student/courses/" + courseId + "/progress")
                        .header("Authorization", "Bearer " + unenrolledToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("BIZ-004"));

        // Unenrolled student CAN save progress on free-preview lesson
        mockMvc.perform(put("/api/v1/student/courses/" + courseId + "/lessons/" + lesson1PreviewId + "/progress")
                        .header("Authorization", "Bearer " + unenrolledToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateLessonProgressRequest(120, 120))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("IN_PROGRESS"));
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

    private void publishCourse(String token, UUID courseId) throws Exception {
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/submit").header("Authorization", "Bearer " + token)).andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/approve").header("Authorization", "Bearer " + token)).andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/publish").header("Authorization", "Bearer " + token)).andExpect(status().isOk());
    }

    private UUID createSection(String token, UUID courseId, String title) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/sections")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateSectionRequest(title, 0))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/id").asText());
    }

    private UUID createDraftLesson(String token, UUID courseId, UUID sectionId, String title, int sortOrder, boolean freePreview, UUID videoAssetId) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/sections/" + sectionId + "/lessons")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateLessonRequest(
                                title, "وصف", sortOrder, freePreview, 5, videoAssetId))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/id").asText());
    }

    private UUID createAndPublishLesson(String token, UUID courseId, UUID sectionId, String title, int sortOrder, boolean freePreview, UUID videoAssetId) throws Exception {
        UUID lessonId = createDraftLesson(token, courseId, sectionId, title, sortOrder, freePreview, videoAssetId);
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/lessons/" + lessonId + "/submit").header("Authorization", "Bearer " + token)).andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/lessons/" + lessonId + "/approve").header("Authorization", "Bearer " + token)).andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/lessons/" + lessonId + "/publish").header("Authorization", "Bearer " + token)).andExpect(status().isOk());
        return lessonId;
    }

    private UUID insertReadyVideo(UUID teacherId, String providerVideoId, int durationSec) {
        UUID assetId = UUID.randomUUID();
        jdbcClient.sql("""
                INSERT INTO video_assets (id, teacher_id, provider, provider_video_id, title, status, duration_sec, uploaded_by, created_at)
                VALUES (:id, :tid, 'mock', :pvid, :pvid, 'READY', :dur, :tid, now())
                """)
                .param("id", assetId)
                .param("tid", teacherId)
                .param("pvid", providerVideoId)
                .param("dur", durationSec)
                .update();
        return assetId;
    }
}
