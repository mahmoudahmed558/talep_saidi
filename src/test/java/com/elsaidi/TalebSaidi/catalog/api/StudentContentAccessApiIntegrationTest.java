package com.elsaidi.TalebSaidi.catalog.api;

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
import com.elsaidi.TalebSaidi.media.infrastructure.video.MockVideoProvider;
import com.elsaidi.TalebSaidi.teacherspace.api.CreateTeacherSpaceRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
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
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@EnabledIf("isPostgres18Available")
@DisplayName("Student Content Access & BR-01 Anti-Tampering Integration Tests (CAT-007, ENR-001)")
class StudentContentAccessApiIntegrationTest {

    private static Postgres18TestServer postgres;

    @Autowired private WebApplicationContext webApplicationContext;
    @Autowired private UserLifecycleService userLifecycleService;
    @Autowired private PasswordHashService passwordHashService;
    @Autowired private RateLimitStore rateLimitStore;
    @Autowired private MockVideoProvider mockVideoProvider;
    @Autowired private JdbcClient jdbcClient;
    @Autowired private EnrollmentRepository enrollmentRepository;
    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

    private static boolean fixtureReady = false;
    private static UUID teacherId;
    private static String teacherToken;

    private static UUID studentEnrolledId;
    private static String studentEnrolledToken;

    private static UUID studentUnenrolledId;
    private static String studentUnenrolledToken;

    private static UUID studentSuspendedId;
    private static String studentSuspendedToken;

    private static UUID studentExpiredId;
    private static String studentExpiredToken;

    private static UUID coursePublishedId;
    private static UUID courseDraftId;

    private static UUID sectionVisibleId;
    private static UUID sectionHiddenId;

    private static UUID lessonFreePreviewId;
    private static UUID lessonProtectedId;
    private static UUID lessonDraftId;
    private static UUID lessonRejectedId;
    private static UUID lessonArchivedId;
    private static UUID lessonInHiddenSectionId;

    private static UUID attachmentProtectedId;
    private static UUID attachmentDraftLessonId;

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
            String pass = "Secure#Pass2026";
            String hash = passwordHashService.hash(pass);
            String runId = String.format(java.util.Locale.ROOT, "%06d", Math.abs(UUID.randomUUID().hashCode() % 900000) + 100000);

            // 1. Admin & Teacher
            userLifecycleService.createAccount("010" + runId + "01", "sec-admin" + runId + "@test.com", hash, "Admin", UserRole.SUPER_ADMIN, true);
            String adminToken = loginAndGetToken("010" + runId + "01", pass);

            UserAccountView tv = userLifecycleService.createAccount("010" + runId + "02", "sec-teacher" + runId + "@test.com", hash, "مستر أحمد", UserRole.TEACHER, true);
            teacherId = tv.id();
            teacherToken = loginAndGetToken("010" + runId + "02", pass);

            mockMvc.perform(post("/api/v1/admin/teachers")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                    teacherId, "مستر أحمد فيزياء", "ahmed-phys-" + runId, "فيزياء", "نبذة", 5000, 10))))
                    .andExpect(status().isCreated());

            // 2. Students
            UserAccountView s1 = userLifecycleService.createStudentAccount("010" + runId + "03", "s1-" + runId + "@test.com", hash, "طالب مشترك", GradeLevel.SEC_2, "سوهاج", "01099991111", true);
            studentEnrolledId = s1.id();
            studentEnrolledToken = loginAndGetToken("010" + runId + "03", pass);

            UserAccountView s2 = userLifecycleService.createStudentAccount("010" + runId + "04", "s2-" + runId + "@test.com", hash, "طالب غير مشترك", GradeLevel.SEC_2, "قنا", "01099992222", true);
            studentUnenrolledId = s2.id();
            studentUnenrolledToken = loginAndGetToken("010" + runId + "04", pass);

            UserAccountView s3 = userLifecycleService.createStudentAccount("010" + runId + "05", "s3-" + runId + "@test.com", hash, "طالب موقوف", GradeLevel.SEC_2, "أسيوط", "01099993333", true);
            studentSuspendedId = s3.id();
            studentSuspendedToken = loginAndGetToken("010" + runId + "05", pass);

            UserAccountView s4 = userLifecycleService.createStudentAccount("010" + runId + "06", "s4-" + runId + "@test.com", hash, "طالب منتهي اشتراكه", GradeLevel.SEC_2, "الأقصر", "01099994444", true);
            studentExpiredId = s4.id();
            studentExpiredToken = loginAndGetToken("010" + runId + "06", pass);

            // 3. Courses
            // Published Course 1
            MvcResult c1Res = mockMvc.perform(post("/api/v1/teacher/courses")
                            .header("Authorization", "Bearer " + teacherToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateCourseRequest(
                                    "فيزياء الحركة الموجية", "wave-motion", "كورس الحركة الموجية", CourseGradeLevel.SEC_2, "covers/c1.jpg", 15000, "EGP"))))
                    .andExpect(status().isCreated())
                    .andReturn();
            coursePublishedId = UUID.fromString(objectMapper.readTree(c1Res.getResponse().getContentAsString()).path("data").path("id").asText());

            // Draft Course 2
            MvcResult c2Res = mockMvc.perform(post("/api/v1/teacher/courses")
                            .header("Authorization", "Bearer " + teacherToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateCourseRequest(
                                    "فيزياء المغناطيسية مسودة", "mag-draft", "مسودة مغناطيسية", CourseGradeLevel.SEC_2, "covers/c2.jpg", 12000, "EGP"))))
                    .andExpect(status().isCreated())
                    .andReturn();
            courseDraftId = UUID.fromString(objectMapper.readTree(c2Res.getResponse().getContentAsString()).path("data").path("id").asText());

            // 4. Sections in Course 1
            MvcResult sec1Res = mockMvc.perform(post("/api/v1/teacher/courses/" + coursePublishedId + "/sections")
                            .header("Authorization", "Bearer " + teacherToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateSectionRequest("الفصل الأول: الحركة الاهتزازية", 0))))
                    .andExpect(status().isCreated())
                    .andReturn();
            sectionVisibleId = UUID.fromString(objectMapper.readTree(sec1Res.getResponse().getContentAsString()).path("data").path("id").asText());

            MvcResult sec2Res = mockMvc.perform(post("/api/v1/teacher/courses/" + coursePublishedId + "/sections")
                            .header("Authorization", "Bearer " + teacherToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateSectionRequest("الفصل الثاني: الباب المخفي", 1))))
                    .andExpect(status().isCreated())
                    .andReturn();
            sectionHiddenId = UUID.fromString(objectMapper.readTree(sec2Res.getResponse().getContentAsString()).path("data").path("id").asText());

            // Hide Section 2
            mockMvc.perform(patch("/api/v1/teacher/courses/" + coursePublishedId + "/sections/" + sectionHiddenId + "/hide")
                            .header("Authorization", "Bearer " + teacherToken))
                    .andExpect(status().isOk());

            // 5. Lessons in Section 1 (Visible)
            // Video asset upload ticket simulation
            UUID v1 = createReadyVideoAsset("vid-preview", 600);
            UUID v2 = createReadyVideoAsset("vid-protected", 1800);
            UUID v6 = createReadyVideoAsset("vid-hidden-sec", 1200);

            // Lesson 1: Free Preview
            lessonFreePreviewId = createLesson(coursePublishedId, sectionVisibleId, "الدرس الأول: مقدمة الحركة الاهتزازية (معاينة مجانية)", 0, true, v1);
            approveAndPublishLesson(coursePublishedId, lessonFreePreviewId);

            // Lesson 2: Protected Non-Preview
            lessonProtectedId = createLesson(coursePublishedId, sectionVisibleId, "الدرس الثاني: خصائص الأمواج (محمي)", 1, false, v2);
            attachmentProtectedId = addAttachment(coursePublishedId, lessonProtectedId, "ملخص_الأمواج.pdf", "application/pdf", 1024L * 500);
            approveAndPublishLesson(coursePublishedId, lessonProtectedId);

            // Lesson 3: Draft lesson (never submitted/approved)
            lessonDraftId = createLesson(coursePublishedId, sectionVisibleId, "الدرس الثالث: مسودة تجريبية", 2, false, null);
            attachmentDraftLessonId = addAttachment(coursePublishedId, lessonDraftId, "مسودة_واجب.pdf", "application/pdf", 1024L * 100);

            // Lesson 4: Rejected lesson
            lessonRejectedId = createLesson(coursePublishedId, sectionVisibleId, "الدرس الرابع: درس مرفوض", 3, false, null);
            mockMvc.perform(post("/api/v1/teacher/courses/" + coursePublishedId + "/lessons/" + lessonRejectedId + "/submit")
                            .header("Authorization", "Bearer " + teacherToken))
                    .andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/teacher/courses/" + coursePublishedId + "/lessons/" + lessonRejectedId + "/reject")
                            .header("Authorization", "Bearer " + teacherToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new ContentWorkflowActionRequest("جودة الصوت غير مقبولة"))))
                    .andExpect(status().isOk());

            // Lesson 5: Archived lesson
            UUID v5 = createReadyVideoAsset("vid-archived", 900);
            lessonArchivedId = createLesson(coursePublishedId, sectionVisibleId, "الدرس الخامس: درس مؤرشف", 4, false, v5);
            approveAndPublishLesson(coursePublishedId, lessonArchivedId);
            mockMvc.perform(delete("/api/v1/teacher/courses/" + coursePublishedId + "/lessons/" + lessonArchivedId)
                            .header("Authorization", "Bearer " + teacherToken))
                    .andExpect(status().isOk());

            // Lesson 6: Published lesson in HIDDEN section
            lessonInHiddenSectionId = createLesson(coursePublishedId, sectionHiddenId, "الدرس السادس: درس في قسم مخفي", 0, false, v6);
            approveAndPublishLesson(coursePublishedId, lessonInHiddenSectionId);

            // Approve & Publish Course 1
            mockMvc.perform(post("/api/v1/teacher/courses/" + coursePublishedId + "/submit")
                            .header("Authorization", "Bearer " + teacherToken))
                    .andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/teacher/courses/" + coursePublishedId + "/approve")
                            .header("Authorization", "Bearer " + teacherToken))
                    .andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/teacher/courses/" + coursePublishedId + "/publish")
                            .header("Authorization", "Bearer " + teacherToken))
                    .andExpect(status().isOk());

            // 6. Setup Enrollments
            // Student 1: Active
            enrollmentRepository.saveAndFlush(Enrollment.createOpenEnded(studentEnrolledId, coursePublishedId, EnrollmentSource.CODE));

            // Student 3: Suspended
            Enrollment s3Enroll = Enrollment.createOpenEnded(studentSuspendedId, coursePublishedId, EnrollmentSource.CODE);
            s3Enroll.suspend();
            enrollmentRepository.saveAndFlush(s3Enroll);

            // Student 4: Expired
            Enrollment s4Enroll = Enrollment.create(
                    studentExpiredId,
                    coursePublishedId,
                    EnrollmentSource.MANUAL,
                    Instant.now().minus(40, ChronoUnit.DAYS),
                    Instant.now().minus(2, ChronoUnit.DAYS)
            );
            enrollmentRepository.saveAndFlush(s4Enroll);

            fixtureReady = true;
        }
    }

    @Nested
    @DisplayName("1. Free Preview & Public Access Tests")
    class FreePreviewTests {

        @Test
        @DisplayName("Guest visitor: can view free preview lesson without authentication (200 OK)")
        void guestVisitorCanViewFreePreview() throws Exception {
            mockMvc.perform(get("/api/v1/courses/" + coursePublishedId + "/lessons/" + lessonFreePreviewId))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.id").value(lessonFreePreviewId.toString()))
                    .andExpect(jsonPath("$.data.freePreview").value(true))
                    .andExpect(jsonPath("$.data.hasFullAccess").value(true))
                    .andExpect(jsonPath("$.data.title").value("الدرس الأول: مقدمة الحركة الاهتزازية (معاينة مجانية)"));
        }

        @Test
        @DisplayName("Unenrolled student: can view free preview lesson (200 OK)")
        void unenrolledStudentCanViewFreePreview() throws Exception {
            mockMvc.perform(get("/api/v1/courses/" + coursePublishedId + "/lessons/" + lessonFreePreviewId)
                            .header("Authorization", "Bearer " + studentUnenrolledToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.id").value(lessonFreePreviewId.toString()))
                    .andExpect(jsonPath("$.data.freePreview").value(true));
        }

        @Test
        @DisplayName("Guest visitor: requesting non-preview lesson returns 401 Unauthorized")
        void guestVisitorRequestingNonPreviewReturns401() throws Exception {
            mockMvc.perform(get("/api/v1/courses/" + coursePublishedId + "/lessons/" + lessonProtectedId))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("SEC-001"));
        }
    }

    @Nested
    @DisplayName("2. Student Enrollment Access Control (BR-01, ENR-001)")
    class StudentEnrollmentAccessTests {

        @Test
        @DisplayName("Unenrolled student: requesting non-preview lesson returns 403 BIZ-004 ENROLLMENT_REQUIRED")
        void unenrolledStudentReturns403() throws Exception {
            mockMvc.perform(get("/api/v1/courses/" + coursePublishedId + "/lessons/" + lessonProtectedId)
                            .header("Authorization", "Bearer " + studentUnenrolledToken))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("BIZ-004"));
        }

        @Test
        @DisplayName("Enrolled student: with ACTIVE subscription can view non-preview lesson (200 OK)")
        void enrolledStudentCanViewProtectedLesson() throws Exception {
            mockMvc.perform(get("/api/v1/courses/" + coursePublishedId + "/lessons/" + lessonProtectedId)
                            .header("Authorization", "Bearer " + studentEnrolledToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.id").value(lessonProtectedId.toString()))
                    .andExpect(jsonPath("$.data.freePreview").value(false))
                    .andExpect(jsonPath("$.data.hasFullAccess").value(true))
                    .andExpect(jsonPath("$.data.attachments.length()").value(1))
                    .andExpect(jsonPath("$.data.attachments[0].fileName").value("ملخص_الأمواج.pdf"));
        }

        @Test
        @DisplayName("Suspended enrollment student: requesting non-preview lesson returns 403 BIZ-004")
        void suspendedStudentReturns403() throws Exception {
            mockMvc.perform(get("/api/v1/courses/" + coursePublishedId + "/lessons/" + lessonProtectedId)
                            .header("Authorization", "Bearer " + studentSuspendedToken))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("BIZ-004"));
        }

        @Test
        @DisplayName("Expired enrollment student: requesting non-preview lesson returns 403 BIZ-004")
        void expiredStudentReturns403() throws Exception {
            mockMvc.perform(get("/api/v1/courses/" + coursePublishedId + "/lessons/" + lessonProtectedId)
                            .header("Authorization", "Bearer " + studentExpiredToken))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("BIZ-004"));
        }
    }

    @Nested
    @DisplayName("3. Direct-ID Negative Tampering Tests (BR-01 Fail-Closed)")
    class DirectIdTamperingTests {

        @Test
        @DisplayName("Direct-ID to DRAFT course: returns 404 COURSE_NOT_FOUND (fail closed)")
        void draftCourseReturns404() throws Exception {
            mockMvc.perform(get("/api/v1/courses/" + courseDraftId + "/lessons/" + lessonProtectedId)
                            .header("Authorization", "Bearer " + studentEnrolledToken))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("CAT-001"));
        }

        @Test
        @DisplayName("Direct-ID to DRAFT lesson in published course: returns 404 LESSON_NOT_FOUND")
        void draftLessonReturns404() throws Exception {
            mockMvc.perform(get("/api/v1/courses/" + coursePublishedId + "/lessons/" + lessonDraftId)
                            .header("Authorization", "Bearer " + studentEnrolledToken))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("CAT-010"));
        }

        @Test
        @DisplayName("Direct-ID to REJECTED lesson in published course: returns 404 LESSON_NOT_FOUND")
        void rejectedLessonReturns404() throws Exception {
            mockMvc.perform(get("/api/v1/courses/" + coursePublishedId + "/lessons/" + lessonRejectedId)
                            .header("Authorization", "Bearer " + studentEnrolledToken))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("CAT-010"));
        }

        @Test
        @DisplayName("Direct-ID to ARCHIVED (soft-deleted) lesson: returns 404 LESSON_NOT_FOUND")
        void archivedLessonReturns404() throws Exception {
            mockMvc.perform(get("/api/v1/courses/" + coursePublishedId + "/lessons/" + lessonArchivedId)
                            .header("Authorization", "Bearer " + studentEnrolledToken))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("CAT-010"));
        }

        @Test
        @DisplayName("Direct-ID to lesson inside HIDDEN section: returns 404 LESSON_NOT_FOUND")
        void hiddenSectionLessonReturns404() throws Exception {
            mockMvc.perform(get("/api/v1/courses/" + coursePublishedId + "/lessons/" + lessonInHiddenSectionId)
                            .header("Authorization", "Bearer " + studentEnrolledToken))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("CAT-010"));
        }

        @Test
        @DisplayName("Direct-ID mismatch: lesson belonging to Course 1 requested via Course 2 URL returns 404")
        void mismatchedCourseLessonReturns404() throws Exception {
            mockMvc.perform(get("/api/v1/courses/" + courseDraftId + "/lessons/" + lessonFreePreviewId))
                    .andExpect(status().isNotFound());
        }
    }

    @Nested
    @DisplayName("4. Attachment Security & Direct-ID Tests")
    class AttachmentAccessTests {

        @Test
        @DisplayName("Unenrolled student accessing protected lesson attachment returns 403 BIZ-004")
        void unenrolledStudentAttachmentDenied() throws Exception {
            mockMvc.perform(get("/api/v1/courses/" + coursePublishedId + "/lessons/" + lessonProtectedId + "/attachments/" + attachmentProtectedId)
                            .header("Authorization", "Bearer " + studentUnenrolledToken))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("BIZ-004"));
        }

        @Test
        @DisplayName("Enrolled student accessing protected lesson attachment succeeds (200 OK)")
        void enrolledStudentAttachmentGranted() throws Exception {
            mockMvc.perform(get("/api/v1/courses/" + coursePublishedId + "/lessons/" + lessonProtectedId + "/attachments/" + attachmentProtectedId)
                            .header("Authorization", "Bearer " + studentEnrolledToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.id").value(attachmentProtectedId.toString()))
                    .andExpect(jsonPath("$.data.fileName").value("ملخص_الأمواج.pdf"))
                    .andExpect(jsonPath("$.data.contentType").value("application/pdf"));
        }

        @Test
        @DisplayName("Direct-ID to attachment on DRAFT lesson returns 404")
        void draftLessonAttachmentReturns404() throws Exception {
            mockMvc.perform(get("/api/v1/courses/" + coursePublishedId + "/lessons/" + lessonDraftId + "/attachments/" + attachmentDraftLessonId)
                            .header("Authorization", "Bearer " + studentEnrolledToken))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("CAT-010"));
        }
    }

    @Nested
    @DisplayName("5. Student Course Syllabus Navigation (S-03)")
    class SyllabusNavigationTests {

        @Test
        @DisplayName("Unenrolled student sees isLocked=true on non-preview lessons; free-preview is unlocked")
        void unenrolledStudentSyllabus() throws Exception {
            mockMvc.perform(get("/api/v1/courses/" + coursePublishedId + "/syllabus")
                            .header("Authorization", "Bearer " + studentUnenrolledToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.enrolled").value(false))
                    .andExpect(jsonPath("$.data.sections.length()").value(1)) // Hidden section omitted
                    .andExpect(jsonPath("$.data.sections[0].lessons.length()").value(2)) // Draft/rejected/archived omitted
                    .andExpect(jsonPath("$.data.sections[0].lessons[0].id").value(lessonFreePreviewId.toString()))
                    .andExpect(jsonPath("$.data.sections[0].lessons[0].locked").value(false))
                    .andExpect(jsonPath("$.data.sections[0].lessons[1].id").value(lessonProtectedId.toString()))
                    .andExpect(jsonPath("$.data.sections[0].lessons[1].locked").value(true));
        }

        @Test
        @DisplayName("Enrolled student sees isLocked=false across all published lessons")
        void enrolledStudentSyllabus() throws Exception {
            mockMvc.perform(get("/api/v1/courses/" + coursePublishedId + "/syllabus")
                            .header("Authorization", "Bearer " + studentEnrolledToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.enrolled").value(true))
                    .andExpect(jsonPath("$.data.sections[0].lessons[0].locked").value(false))
                    .andExpect(jsonPath("$.data.sections[0].lessons[1].locked").value(false));
        }
    }

    // ==================== Test Helper Methods ====================

    private UUID createLesson(UUID courseId, UUID sectionId, String title, int sortOrder, boolean isPreview, UUID videoAssetId) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/sections/" + sectionId + "/lessons")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateLessonRequest(
                                title, "وصف الدرس", sortOrder, isPreview, 5, videoAssetId))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).path("data").path("id").asText());
    }

    private UUID addAttachment(UUID courseId, UUID lessonId, String fileName, String contentType, long size) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/lessons/" + lessonId + "/attachments")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateLessonAttachmentRequest(
                                "files/" + fileName, fileName, contentType, size))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).path("data").path("id").asText());
    }

    private void approveAndPublishLesson(UUID courseId, UUID lessonId) throws Exception {
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/lessons/" + lessonId + "/submit")
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/lessons/" + lessonId + "/approve")
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/lessons/" + lessonId + "/publish")
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isOk());
    }

    private UUID createReadyVideoAsset(String title, int duration) {
        UUID assetId = UUID.randomUUID();
        String providerVideoId = "mock-" + UUID.randomUUID();
        jdbcClient.sql("""
                INSERT INTO video_assets (id, teacher_id, provider, provider_video_id, title, status, duration_sec, uploaded_by, created_at)
                VALUES (:id, :teacherId, 'mock', :provId, :title, 'READY', :duration, :teacherId, now())
                """)
                .param("id", assetId)
                .param("teacherId", teacherId)
                .param("provId", providerVideoId)
                .param("title", title)
                .param("duration", duration)
                .update();
        return assetId;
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
