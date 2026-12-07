package com.elsaidi.TalebSaidi.learning.api;

import com.elsaidi.TalebSaidi.common.security.PermissionBundle;
import com.elsaidi.TalebSaidi.common.security.StaffPermission;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.identity.api.DeleteStudentAccountRequest;
import com.elsaidi.TalebSaidi.identity.api.ForgotPasswordRequest;
import com.elsaidi.TalebSaidi.identity.api.LoginRequest;
import com.elsaidi.TalebSaidi.identity.api.UpdateOtpCircuitBreakerRequest;
import com.elsaidi.TalebSaidi.identity.api.UserAccountView;
import com.elsaidi.TalebSaidi.identity.application.OtpAbuseGuard;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.GradeLevel;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.teacherspace.api.CreateTeacherSpaceRequest;
import com.elsaidi.TalebSaidi.teacherspace.api.InviteStaffRequest;
import com.elsaidi.TalebSaidi.teacherspace.api.TeamMemberView;
import com.elsaidi.TalebSaidi.teacherspace.application.TeacherSpaceService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Comprehensive PostgreSQL 18 integration tests for Wave 0 frontend-bridge & aggregation tasks:
 * <ul>
 *     <li>Public Teachers Directory ({@code GET /api/v1/public/teachers} & {@code /{slug}})</li>
 *     <li>{@code LRN-003}: Student Progress Dashboard («ساحة الدار» — {@code GET /api/v1/student/dashboard})</li>
 *     <li>{@code TEN-008}: Teacher Workspace Dashboard («ديوان الأستاذ» — {@code GET /api/v1/teacher/dashboard})</li>
 *     <li>{@code AD-05}: Admin OTP Security Controls & Emergency Circuit Breaker</li>
 *     <li>{@code D-012}: Student Self-Service Account Deletion & Anonymization</li>
 * </ul>
 */
@SpringBootTest
@EnabledIf("isPostgres18Available")
class WaveZeroDashboardsAndGapsIntegrationTest {

    private static Postgres18TestServer postgres;

    @Autowired private WebApplicationContext webApplicationContext;
    @Autowired private UserLifecycleService userLifecycleService;
    @Autowired private PasswordHashService passwordHashService;
    @Autowired private TeacherSpaceService teacherSpaceService;
    @Autowired private OtpAbuseGuard otpAbuseGuard;
    @Autowired private JdbcTemplate jdbcTemplate;

    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private static boolean seeded = false;

    private static final String DEFAULT_PASSWORD = "StrongP@ssw0rd!123";

    private static UUID adminId;
    private static String adminToken;
    private static String supportToken;

    private static UUID teacherAId;
    private static String teacherASlug;
    private static String teacherAToken;
    private static String moderatorAToken;

    private static UUID teacherBId;
    private static String teacherBSlug;
    private static String teacherBToken;

    private static UUID suspendedTeacherId;
    private static String suspendedTeacherSlug;

    private static UUID studentAId;
    private static String studentAToken;
    private static UUID studentBId;
    private static String studentBToken;

    private static UUID courseA1PublishedId;
    private static UUID lessonA1CompletedId;
    private static UUID lessonA2InProgressId;
    private static UUID examAvailableId;
    private static UUID examUpcomingId;
    private static UUID attemptImmediateGradedId;
    private static UUID attemptManualUnreleasedId;
    private static UUID attemptAfterCloseFutureId;
    private static UUID attemptPendingManualId;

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
    static void registerDynamicProperties(DynamicPropertyRegistry registry) {
        if (postgres != null) {
            registry.add("spring.datasource.url", postgres::getJdbcUrl);
            registry.add("spring.datasource.username", postgres::getUsername);
            registry.add("spring.datasource.password", postgres::getPassword);
        }
    }

    @BeforeEach
    void setUp() throws Exception {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();

        if (!seeded) {
            seedFixtures();
            seeded = true;
        }
    }

    private void seedFixtures() throws Exception {
        String hash = passwordHashService.hash(DEFAULT_PASSWORD);
        String runId = String.valueOf(System.currentTimeMillis()).substring(7);
        Instant now = Instant.now();

        // 1. Admin & Support
        String adminPhone = "010" + runId + "01";
        UserAccountView admin = userLifecycleService.createAccount(
                adminPhone, "admin-w0-" + runId + "@saidi.com", hash, "Super Admin W0", UserRole.SUPER_ADMIN, true);
        adminId = admin.id();
        adminToken = loginAndGetAccessToken(adminPhone, DEFAULT_PASSWORD, "fp-admin-" + runId);

        String supportPhone = "010" + runId + "02";
        userLifecycleService.createAccount(
                supportPhone, "support-w0-" + runId + "@saidi.com", hash, "Support W0", UserRole.SUPPORT, true);
        supportToken = loginAndGetAccessToken(supportPhone, DEFAULT_PASSWORD, "fp-support-" + runId);

        // 2. Teacher A (Physics) + Moderator A
        String teacherAPhone = "010" + runId + "03";
        UserAccountView teacherA = userLifecycleService.createAccount(
                teacherAPhone, "teacherA-w0-" + runId + "@saidi.com", hash, "أستاذ محمود الصعيدي", UserRole.TEACHER, true);
        teacherAId = teacherA.id();
        teacherASlug = "ustaz-mahmoud-" + runId;
        teacherSpaceService.createTeacherSpace(new CreateTeacherSpaceRequest(
                teacherAId, "الأستاذ محمود الصعيدي", teacherASlug, "الفيزياء", "خبير فيزياء الثانوية بالصعيد", 5000, 5, 200, 3000
        ));
        teacherAToken = loginAndGetAccessToken(teacherAPhone, DEFAULT_PASSWORD, "fp-teacherA-" + runId);

        String modAPhone = "010" + runId + "04";
        TeamMemberView modA = teacherSpaceService.inviteStaffMember(
                teacherAId,
                new InviteStaffRequest(
                        "المشرف أحمد",
                        modAPhone,
                        "modA-w0-" + runId + "@saidi.com",
                        DEFAULT_PASSWORD,
                        PermissionBundle.CONTENT,
                        Set.of(StaffPermission.REPORTS_VIEW)
                )
        );
        moderatorAToken = loginAndGetAccessToken(modAPhone, DEFAULT_PASSWORD, "fp-modA-" + runId);

        // 3. Teacher B (Chemistry)
        String teacherBPhone = "010" + runId + "05";
        UserAccountView teacherB = userLifecycleService.createAccount(
                teacherBPhone, "teacherB-w0-" + runId + "@saidi.com", hash, "أستاذ حسن الكيميائي", UserRole.TEACHER, true);
        teacherBId = teacherB.id();
        teacherBSlug = "ustaz-hassan-" + runId;
        teacherSpaceService.createTeacherSpace(new CreateTeacherSpaceRequest(
                teacherBId, "الأستاذ حسن الكيميائي", teacherBSlug, "الكيمياء", "شرح الكيمياء العضوية", 5000, 5, 200, 3000
        ));
        teacherBToken = loginAndGetAccessToken(teacherBPhone, DEFAULT_PASSWORD, "fp-teacherB-" + runId);

        // 4. Suspended Teacher C (must NEVER appear in public directory)
        String teacherCPhone = "010" + runId + "06";
        UserAccountView teacherC = userLifecycleService.createAccount(
                teacherCPhone, "teacherC-w0-" + runId + "@saidi.com", hash, "Suspended Teacher", UserRole.TEACHER, true);
        suspendedTeacherId = teacherC.id();
        suspendedTeacherSlug = "suspended-teacher-" + runId;
        teacherSpaceService.createTeacherSpace(new CreateTeacherSpaceRequest(
                suspendedTeacherId, "أستاذ موقوف", suspendedTeacherSlug, "الأحياء", "حساب موقوف", 1000, 2, 50, 500
        ));
        teacherSpaceService.suspendTeacherSpace(suspendedTeacherId, "Testing directory exclusion", null);

        // 5. Students A & B
        String studentAPhone = "011" + runId + "07";
        UserAccountView studentA = userLifecycleService.createStudentAccount(
                studentAPhone, "studentA-w0-" + runId + "@saidi.com", hash, "طالب صعيدي أ", GradeLevel.SEC_3, "QENA", "012" + runId + "91", true);
        studentAId = studentA.id();
        studentAToken = loginAndGetAccessToken(studentAPhone, DEFAULT_PASSWORD, "fp-studentA-" + runId);

        String studentBPhone = "011" + runId + "08";
        UserAccountView studentB = userLifecycleService.createStudentAccount(
                studentBPhone, "studentB-w0-" + runId + "@saidi.com", hash, "طالب صعيدي ب", GradeLevel.SEC_2, "ASSIUT", "012" + runId + "92", true);
        studentBId = studentB.id();
        studentBToken = loginAndGetAccessToken(studentBPhone, DEFAULT_PASSWORD, "fp-studentB-" + runId);

        // 6. Seed Teacher A Courses (1 PUBLISHED, 1 DRAFT, 1 PENDING_REVIEW)
        courseA1PublishedId = UUID.randomUUID();
        UUID courseA2DraftId = UUID.randomUUID();
        UUID courseA3PendingId = UUID.randomUUID();

        jdbcTemplate.update("""
                INSERT INTO courses (id, teacher_id, title, slug, description, grade_level, price_minor, currency,
                                     status, created_by, approved_by, approved_at, published_by, published_at)
                VALUES (?, ?, 'فيزياء التيار الكهربي 3ث', ?, 'شرح شامل للفصل الأول', 'SEC_3', 15000, 'EGP',
                        'PUBLISHED', ?, ?, ?, ?, ?)
                """,
                courseA1PublishedId, teacherAId, "physics-sec3-" + runId,
                teacherAId, teacherAId, Timestamp.from(now), teacherAId, Timestamp.from(now));

        jdbcTemplate.update("""
                INSERT INTO courses (id, teacher_id, title, slug, grade_level, price_minor, currency, status, created_by)
                VALUES (?, ?, 'مسودة الفيزياء الحديثة', ?, 'SEC_3', 12000, 'EGP', 'DRAFT', ?)
                """,
                courseA2DraftId, teacherAId, "physics-draft-" + runId, teacherAId);

        jdbcTemplate.update("""
                INSERT INTO courses (id, teacher_id, title, slug, grade_level, price_minor, currency,
                                     status, created_by, submitted_by, submitted_at, review_note)
                VALUES (?, ?, 'مراجعة ليلة الامتحان', ?, 'SEC_3', 8000, 'EGP',
                        'PENDING_REVIEW', ?, ?, ?, 'جاهز لمراجعة الأستاذ')
                """,
                courseA3PendingId, teacherAId, "physics-review-" + runId, modA.staffUserId(), modA.staffUserId(), Timestamp.from(now));

        // Seed Teacher B Published Course (isolated from Teacher A & Student A)
        UUID courseBPublishedId = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO courses (id, teacher_id, title, slug, grade_level, price_minor, currency,
                                     status, created_by, approved_by, approved_at, published_by, published_at)
                VALUES (?, ?, 'الكيمياء العضوية 3ث', ?, 'SEC_3', 14000, 'EGP',
                        'PUBLISHED', ?, ?, ?, ?, ?)
                """,
                courseBPublishedId, teacherBId, "chem-sec3-" + runId,
                teacherBId, teacherBId, Timestamp.from(now), teacherBId, Timestamp.from(now));

        // 7. Sections & Lessons in Teacher A's published course (including hidden/draft/deleted exclusions)
        UUID visibleSectionId = UUID.randomUUID();
        UUID hiddenSectionId = UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO course_sections (id, course_id, title, sort_order, hidden) VALUES (?, ?, 'الباب الأول', 1, FALSE)",
                visibleSectionId, courseA1PublishedId);
        jdbcTemplate.update("INSERT INTO course_sections (id, course_id, title, sort_order, hidden) VALUES (?, ?, 'باب مخفي', 2, TRUE)",
                hiddenSectionId, courseA1PublishedId);

        UUID videoAsset1 = UUID.randomUUID();
        UUID videoAsset2 = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO video_assets (id, teacher_id, provider, provider_video_id, title, duration_sec, status, uploaded_by)
                VALUES (?, ?, 'mock', ?, 'فيديو الدرس الأول', 1000, 'READY', ?),
                       (?, ?, 'mock', ?, 'فيديو الدرس الثاني', 1200, 'READY', ?)
                """,
                videoAsset1, teacherAId, "vid1-" + runId, teacherAId,
                videoAsset2, teacherAId, "vid2-" + runId, teacherAId);

        lessonA1CompletedId = UUID.randomUUID();
        lessonA2InProgressId = UUID.randomUUID();
        UUID lessonA3NotStartedId = UUID.randomUUID();
        UUID lessonDraftExcludedId = UUID.randomUUID();
        UUID lessonHiddenSectionExcludedId = UUID.randomUUID();

        insertPublishedLesson(lessonA1CompletedId, courseA1PublishedId, visibleSectionId, "الدرس الأول: قانون أوم", 1, videoAsset1, teacherAId, now);
        insertPublishedLesson(lessonA2InProgressId, courseA1PublishedId, visibleSectionId, "الدرس الثاني: كيرشوف", 2, videoAsset2, teacherAId, now);
        insertPublishedLesson(lessonA3NotStartedId, courseA1PublishedId, visibleSectionId, "الدرس الثالث: المقاومة النوعية", 3, null, teacherAId, now);
        insertPublishedLesson(lessonHiddenSectionExcludedId, courseA1PublishedId, hiddenSectionId, "درس في باب مخفي", 1, null, teacherAId, now);

        jdbcTemplate.update("""
                INSERT INTO lessons (id, course_id, section_id, title, sort_order, status, created_by, submitted_by, submitted_at)
                VALUES (?, ?, ?, 'درس قيد المراجعة', 4, 'PENDING_REVIEW', ?, ?, ?)
                """,
                lessonDraftExcludedId, courseA1PublishedId, visibleSectionId, modA.staffUserId(), modA.staffUserId(), Timestamp.from(now));

        // 8. Enrollments & Lesson Progress (Student A in Course A1; Student B in Course B)
        jdbcTemplate.update("""
                INSERT INTO enrollments (id, student_id, course_id, source, status, starts_at)
                VALUES (?, ?, ?, 'CODE', 'ACTIVE', ?),
                       (?, ?, ?, 'CODE', 'ACTIVE', ?)
                """,
                UUID.randomUUID(), studentAId, courseA1PublishedId, Timestamp.from(now.minus(Duration.ofDays(3))),
                UUID.randomUUID(), studentBId, courseBPublishedId, Timestamp.from(now.minus(Duration.ofDays(2))));

        // Student A progress: Lesson 1 COMPLETED (800s watched), Lesson 2 IN_PROGRESS (350s pos, 400s watched)
        jdbcTemplate.update("""
                INSERT INTO lesson_progress (student_id, lesson_id, last_position_sec, watched_sec, views_used, completed_at, updated_at)
                VALUES (?, ?, 950, 800, 1, ?, ?),
                       (?, ?, 350, 400, 1, NULL, ?)
                """,
                studentAId, lessonA1CompletedId, Timestamp.from(now.minus(Duration.ofHours(5))), Timestamp.from(now.minus(Duration.ofHours(5))),
                studentAId, lessonA2InProgressId, Timestamp.from(now.minus(Duration.ofMinutes(20))));

        // 9. Assessments & Attempts for ASM-014 Result Disclosure Verification
        examAvailableId = insertPublishedExam(teacherAId, courseA1PublishedId, "EXAM", "امتحان الفصل الأول المتاح",
                now.minus(Duration.ofHours(1)), now.plus(Duration.ofHours(3)), 45, "IMMEDIATE", null, new BigDecimal("20.00"));
        examUpcomingId = insertPublishedExam(teacherAId, courseA1PublishedId, "EXAM", "امتحان الأسبوع القادم",
                now.plus(Duration.ofDays(2)), now.plus(Duration.ofDays(2).plusHours(2)), 60, "IMMEDIATE", null, new BigDecimal("30.00"));
        UUID examManualUnreleasedId = insertPublishedExam(teacherAId, courseA1PublishedId, "EXAM", "امتحان إعلان يدوي لم يُنشر بعد",
                now.minus(Duration.ofDays(2)), now.minus(Duration.ofDays(1)), 45, "MANUAL", null, new BigDecimal("20.00"));
        UUID examAfterCloseOpenId = insertPublishedExam(teacherAId, courseA1PublishedId, "EXAM", "امتحان بعد الإغلاق وما زال مفتوحاً",
                now.minus(Duration.ofHours(2)), now.plus(Duration.ofHours(4)), 45, "AFTER_CLOSE", null, new BigDecimal("20.00"));

        attemptImmediateGradedId = UUID.randomUUID();
        attemptManualUnreleasedId = UUID.randomUUID();
        attemptAfterCloseFutureId = UUID.randomUUID();
        attemptPendingManualId = UUID.randomUUID();

        // Attempt 1: IMMEDIATE + GRADED -> score MUST be visible (18.00)
        insertSubmittedAttempt(attemptImmediateGradedId, examAvailableId, studentAId, 1, "GRADED",
                now.minus(Duration.ofMinutes(50)), new BigDecimal("18.00"));
        // Make examAvailableId have max_attempts = 2 so it ALSO remains available for 2nd attempt!
        jdbcTemplate.update("UPDATE exams SET max_attempts = 2 WHERE id = ?", examAvailableId);

        // Attempt 2: MANUAL + GRADED + results_released_at IS NULL -> score MUST BE HIDDEN (null)
        insertSubmittedAttempt(attemptManualUnreleasedId, examManualUnreleasedId, studentAId, 1, "GRADED",
                now.minus(Duration.ofMinutes(40)), new BigDecimal("19.50"));

        // Attempt 3: AFTER_CLOSE + GRADED + ends_at in future -> score MUST BE HIDDEN (null)
        insertSubmittedAttempt(attemptAfterCloseFutureId, examAfterCloseOpenId, studentAId, 1, "GRADED",
                now.minus(Duration.ofMinutes(30)), new BigDecimal("17.00"));

        // Attempt 4: PENDING_MANUAL -> score MUST BE HIDDEN (null), and counted in Teacher A's pendingManualGradingAttempts!
        jdbcTemplate.update("""
                INSERT INTO exam_attempts (id, exam_id, student_id, attempt_no, status, submit_reason,
                                           started_at, deadline_at, submitted_at, auto_score, final_score)
                VALUES (?, ?, ?, 1, 'PENDING_MANUAL', 'STUDENT', ?, ?, ?, 10.00, NULL)
                """,
                attemptPendingManualId, examAvailableId, studentBId,
                Timestamp.from(now.minus(Duration.ofMinutes(25))),
                Timestamp.from(now.plus(Duration.ofMinutes(20))),
                Timestamp.from(now.minus(Duration.ofMinutes(10))));

        // 10. Notifications for Student A & Teacher A
        jdbcTemplate.update("""
                INSERT INTO notifications (user_id, type, title, body, read_at)
                VALUES (?, 'COURSE_UPDATE', 'تم إضافة درس كيرشوف', 'ابدأ المذاكرة الآن', NULL),
                       (?, 'WELCOME', 'أهلاً بك في طالب صعيدي', 'نورت الدار', ?),
                       (?, 'REVIEW_SUBMITTED', 'محتوى جديد للمراجعة', 'أرسل المشرف درساً للمراجعة', NULL)
                """,
                studentAId, studentAId, Timestamp.from(now.minus(Duration.ofDays(1))), teacherAId);
    }

    private void insertPublishedLesson(
            UUID lessonId, UUID courseId, UUID sectionId, String title, int sortOrder,
            UUID videoAssetId, UUID teacherId, Instant now) {
        jdbcTemplate.update("""
                INSERT INTO lessons (id, course_id, section_id, title, sort_order, video_asset_id,
                                     status, created_by, reviewed_by, reviewed_at, approved_by, approved_at, published_by, published_at)
                VALUES (?, ?, ?, ?, ?, ?, 'PUBLISHED', ?, ?, ?, ?, ?, ?, ?)
                """,
                lessonId, courseId, sectionId, title, sortOrder, videoAssetId,
                teacherId, teacherId, Timestamp.from(now), teacherId, Timestamp.from(now), teacherId, Timestamp.from(now));
    }

    private UUID insertPublishedExam(
            UUID teacherId, UUID courseId, String kind, String title,
            Instant startsAt, Instant endsAt, int durationMin,
            String resultPolicy, Instant resultsReleasedAt, BigDecimal totalMarks) {
        UUID examId = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO exams (id, teacher_id, course_id, kind, title, starts_at, ends_at, duration_min,
                                   max_attempts, result_policy, total_marks, status, results_released_at, created_by, approved_by)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, 1, ?, ?, 'PUBLISHED', ?, ?, ?)
                """,
                examId, teacherId, courseId, kind, title,
                Timestamp.from(startsAt), Timestamp.from(endsAt), durationMin,
                resultPolicy, totalMarks,
                resultsReleasedAt != null ? Timestamp.from(resultsReleasedAt) : null,
                teacherId, teacherId);
        return examId;
    }

    private void insertSubmittedAttempt(
            UUID attemptId, UUID examId, UUID studentId, int attemptNo,
            String status, Instant submittedAt, BigDecimal finalScore) {
        jdbcTemplate.update("""
                INSERT INTO exam_attempts (id, exam_id, student_id, attempt_no, status, submit_reason,
                                           started_at, deadline_at, submitted_at, auto_score, final_score)
                VALUES (?, ?, ?, ?, ?, 'STUDENT', ?, ?, ?, ?, ?)
                """,
                attemptId, examId, studentId, attemptNo, status,
                Timestamp.from(submittedAt.minus(Duration.ofMinutes(20))),
                Timestamp.from(submittedAt.plus(Duration.ofMinutes(25))),
                Timestamp.from(submittedAt),
                finalScore, finalScore);
    }

    private String loginAndGetAccessToken(String phone, String password, String fingerprint) throws Exception {
        LoginRequest login = new LoginRequest(phone, password);
        MvcResult result = mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Device-Fingerprint", fingerprint)
                        .header("X-Device-Label", "Test Mobile Device")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(login)))
                .andExpect(status().isOk())
                .andReturn();

        return objectMapper.readTree(result.getResponse().getContentAsString())
                .at("/data/accessToken/accessToken").asText();
    }

    // =========================================================================
    // 1. Public Teachers Directory («أهل العلم»)
    // =========================================================================

    @Test
    @DisplayName("Public Directory: Lists active teachers with accurate publishedCoursesCount and hides suspended spaces & PII")
    void publicTeachersDirectory_listsActiveOnlyWithoutPiiOrQuotas() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/public/teachers")
                        .param("page", "0")
                        .param("size", "20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andReturn();

        String rawJson = result.getResponse().getContentAsString();
        assertThat(rawJson).doesNotContain("maxStudents", "maxStaff", "maxVideoAssets", "email");

        JsonNode items = objectMapper.readTree(rawJson).at("/data/items");
        assertThat(items.isArray()).isTrue();

        boolean foundTeacherA = false;
        boolean foundSuspended = false;
        for (JsonNode item : items) {
            String slug = item.get("slug").asText();
            if (teacherASlug.equals(slug)) {
                foundTeacherA = true;
                // Only the 1 PUBLISHED course is counted (DRAFT and PENDING_REVIEW excluded)
                assertThat(item.get("publishedCoursesCount").asLong()).isEqualTo(1L);
                assertThat(item.get("subject").asText()).isEqualTo("الفيزياء");
            }
            if (suspendedTeacherSlug.equals(slug)) {
                foundSuspended = true;
            }
        }
        assertThat(foundTeacherA).isTrue();
        assertThat(foundSuspended).isFalse();

        // Filter by subject
        mockMvc.perform(get("/api/v1/public/teachers").param("subject", "الفيزياء"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[?(@.slug == '" + teacherASlug + "')]").isNotEmpty())
                .andExpect(jsonPath("$.data.items[?(@.slug == '" + teacherBSlug + "')]").isEmpty());

        // Lookup by slug: active -> 200, suspended -> 404 TEN-001
        mockMvc.perform(get("/api/v1/public/teachers/" + teacherASlug))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.publishedCoursesCount").value(1));

        mockMvc.perform(get("/api/v1/public/teachers/" + suspendedTeacherSlug))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TEN-001"));
    }

    // =========================================================================
    // 2. LRN-003: Student Progress Dashboard («ساحة الدار»)
    // =========================================================================

    @Test
    @DisplayName("LRN-003: Enforces @StudentOnly, isolates student data, computes resume lesson, and strictly hides unreleased scores (ASM-014)")
    void studentDashboard_isolatesStudentAndEnforcesAsm014Disclosure() throws Exception {
        // Non-student roles rejected
        mockMvc.perform(get("/api/v1/student/dashboard"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v1/student/dashboard")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SEC-002"));

        // Student A retrieves own dashboard
        MvcResult res = mockMvc.perform(get("/api/v1/student/dashboard")
                        .header("Authorization", "Bearer " + studentAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andReturn();

        JsonNode data = objectMapper.readTree(res.getResponse().getContentAsString()).get("data");

        // Profile
        assertThat(data.at("/profile/studentId").asText()).isEqualTo(studentAId.toString());
        assertThat(data.at("/profile/gradeLevel").asText()).isEqualTo("SEC_3");
        assertThat(data.at("/profile/maskedPhone").asText()).contains("****");

        // Stats: 1 active course, 3 visible published lessons (hidden section & pending lesson excluded!), 1 completed (33%)
        assertThat(data.at("/stats/activeCoursesCount").asInt()).isEqualTo(1);
        assertThat(data.at("/stats/totalPublishedLessonsCount").asInt()).isEqualTo(3);
        assertThat(data.at("/stats/completedLessonsCount").asInt()).isEqualTo(1);
        assertThat(data.at("/stats/overallProgressPercent").asInt()).isEqualTo(33);
        assertThat(data.at("/stats/totalWatchedSeconds").asLong()).isEqualTo(1200L);
        assertThat(data.at("/stats/unreadNotificationsCount").asLong()).isEqualTo(1L);

        // Resume target points directly to Lesson 2 (IN_PROGRESS at 350s)
        assertThat(data.at("/resumeLesson/courseId").asText()).isEqualTo(courseA1PublishedId.toString());
        assertThat(data.at("/resumeLesson/lessonId").asText()).isEqualTo(lessonA2InProgressId.toString());
        assertThat(data.at("/resumeLesson/lastPositionSec").asInt()).isEqualTo(350);

        // Courses list isolated strictly to Student A (never includes Teacher B's course enrolled by Student B)
        JsonNode courses = data.get("courses");
        assertThat(courses).hasSize(1);
        assertThat(courses.get(0).get("courseId").asText()).isEqualTo(courseA1PublishedId.toString());

        // Available & Upcoming exams
        assertThat(data.get("availableAssessments")).extracting(n -> n.get("examId").asText())
                .contains(examAvailableId.toString());
        assertThat(data.get("upcomingExams")).extracting(n -> n.get("examId").asText())
                .containsExactly(examUpcomingId.toString());

        // ASM-014 Result Disclosure Verification across recentAttempts
        JsonNode attempts = data.get("recentAttempts");
        assertThat(attempts).hasSize(3); // Student B's PENDING_MANUAL attempt is NEVER visible to Student A!

        for (JsonNode att : attempts) {
            String attId = att.get("attemptId").asText();
            if (attemptImmediateGradedId.toString().equals(attId)) {
                assertThat(att.get("scoreReleased").asBoolean()).isTrue();
                assertThat(att.get("finalScore").decimalValue()).isEqualByComparingTo("18.00");
            } else if (attemptManualUnreleasedId.toString().equals(attId)) {
                assertThat(att.get("scoreReleased").asBoolean()).isFalse();
                assertThat(att.get("finalScore").isNull()).isTrue();
            } else if (attemptAfterCloseFutureId.toString().equals(attId)) {
                assertThat(att.get("scoreReleased").asBoolean()).isFalse();
                assertThat(att.get("finalScore").isNull()).isTrue();
            }
        }
    }

    // =========================================================================
    // 3. TEN-008: Teacher Workspace Dashboard («ديوان الأستاذ»)
    // =========================================================================

    @Test
    @DisplayName("TEN-008: Isolates tenant metrics between Teacher A & Teacher B and supports bound Moderator context")
    void teacherDashboard_isolatesTenantAndSupportsModerator() throws Exception {
        // Student rejected with 403
        mockMvc.perform(get("/api/v1/teacher/dashboard")
                        .header("Authorization", "Bearer " + studentAToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SEC-002"));

        // Teacher A dashboard
        MvcResult resA = mockMvc.perform(get("/api/v1/teacher/dashboard")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode dataA = objectMapper.readTree(resA.getResponse().getContentAsString()).get("data");

        assertThat(dataA.at("/space/teacherId").asText()).isEqualTo(teacherAId.toString());
        assertThat(dataA.at("/caller/isOwner").asBoolean()).isTrue();
        assertThat(dataA.at("/caller/unreadNotificationsCount").asLong()).isEqualTo(1L);

        assertThat(dataA.at("/counts/totalCourses").asLong()).isEqualTo(3L);
        assertThat(dataA.at("/counts/publishedCourses").asLong()).isEqualTo(1L);
        assertThat(dataA.at("/counts/draftCourses").asLong()).isEqualTo(1L);
        assertThat(dataA.at("/counts/pendingReviewCourses").asLong()).isEqualTo(1L);
        assertThat(dataA.at("/counts/pendingReviewLessons").asLong()).isEqualTo(1L);
        assertThat(dataA.at("/counts/pendingReviewItemsTotal").asLong()).isEqualTo(2L);
        assertThat(dataA.at("/counts/activeStudents").asLong()).isEqualTo(1L);
        assertThat(dataA.at("/counts/pendingManualGradingAttempts").asLong()).isEqualTo(1L);
        assertThat(dataA.at("/counts/activeStaffMembers").asLong()).isEqualTo(1L);
        assertThat(dataA.get("recentPendingReviews")).hasSize(2);

        // Moderator A bound to Teacher A accesses same tenant space with isOwner=false
        MvcResult resMod = mockMvc.perform(get("/api/v1/teacher/dashboard")
                        .header("Authorization", "Bearer " + moderatorAToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode dataMod = objectMapper.readTree(resMod.getResponse().getContentAsString()).get("data");
        assertThat(dataMod.at("/space/teacherId").asText()).isEqualTo(teacherAId.toString());
        assertThat(dataMod.at("/caller/isOwner").asBoolean()).isFalse();
        assertThat(dataMod.at("/counts/totalCourses").asLong()).isEqualTo(3L);

        // Teacher B dashboard sees ONLY Teacher B's 1 course and 0 pending reviews
        MvcResult resB = mockMvc.perform(get("/api/v1/teacher/dashboard")
                        .header("Authorization", "Bearer " + teacherBToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode dataB = objectMapper.readTree(resB.getResponse().getContentAsString()).get("data");
        assertThat(dataB.at("/space/teacherId").asText()).isEqualTo(teacherBId.toString());
        assertThat(dataB.at("/counts/totalCourses").asLong()).isEqualTo(1L);
        assertThat(dataB.at("/counts/pendingReviewItemsTotal").asLong()).isEqualTo(0L);
        assertThat(dataB.at("/counts/pendingManualGradingAttempts").asLong()).isEqualTo(0L);
    }

    // =========================================================================
    // 4. AD-05: Admin OTP Security Controls & Emergency Circuit Breaker
    // =========================================================================

    @Test
    @DisplayName("AD-05: SuperAdmin toggles OTP emergency circuit breaker, halting SMS dispatch immediately and writing audit log")
    void adminOtpCircuitBreaker_togglesLiveAndAudits() throws Exception {
        // Support & Teacher blocked with 403 (@SuperAdminOnly)
        mockMvc.perform(get("/api/v1/admin/security/otp-controls")
                        .header("Authorization", "Bearer " + supportToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SEC-002"));

        try {
            // SuperAdmin inspects initial controls
            mockMvc.perform(get("/api/v1/admin/security/otp-controls")
                            .header("Authorization", "Bearer " + adminToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.circuitBreakerOpen").value(false));

            // SuperAdmin opens emergency circuit breaker
            UpdateOtpCircuitBreakerRequest openReq = new UpdateOtpCircuitBreakerRequest(
                    true, "رصد موجة طلبات رسائل مشبوهة — إيقاف مؤقت للحماية"
            );
            mockMvc.perform(put("/api/v1/admin/security/otp-controls/circuit-breaker")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(openReq)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.circuitBreakerOpen").value(true));

            // Verify live OTP dispatch is halted with 429 SEC-007 BEFORE SMS dispatch
            String targetPhone = jdbcTemplate.queryForObject(
                    "SELECT phone FROM users WHERE id = ?", String.class, studentBId);
            mockMvc.perform(post("/api/v1/auth/password/forgot")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new ForgotPasswordRequest(targetPhone))))
                    .andExpect(status().isTooManyRequests())
                    .andExpect(jsonPath("$.code").value("SEC-007"));

            // Verify audit_log record
            Integer auditCount = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM audit_log WHERE action = 'OTP_CIRCUIT_BREAKER_TOGGLED' AND actor_id = ?",
                    Integer.class, adminId);
            assertThat(auditCount).isNotNull().isGreaterThanOrEqualTo(1);
        } finally {
            // Always restore circuit breaker to closed for subsequent tests
            otpAbuseGuard.updateCircuitBreakerState(false, adminId, "Test cleanup restore", Instant.now());
        }
    }

    // =========================================================================
    // 5. D-012: Student Self-Service Account Deletion & Anonymization
    // =========================================================================

    @Test
    @DisplayName("D-012: Student self-service account deletion verifies password, erases activity/PII, evicts session, and preserves enrollment FK")
    void studentSelfAccountDeletion_verifiesPasswordAndErasesPiiPerD012() throws Exception {
        String runId = String.format("%06d", Math.floorMod(System.nanoTime(), 1_000_000L));
        String disposablePhone = "01512" + runId;
        String hash = passwordHashService.hash(DEFAULT_PASSWORD);

        UserAccountView disposableStudent = userLifecycleService.createStudentAccount(
                disposablePhone,
                "delete-me-" + runId + "@saidi.com",
                hash,
                "طالب يطلب حذف حسابه",
                GradeLevel.SEC_1,
                "LUXOR",
                "01099" + runId,
                true
        );
        UUID disposableId = disposableStudent.id();
        String disposableToken = loginAndGetAccessToken(disposablePhone, DEFAULT_PASSWORD, "fp-delete-" + runId);

        // Seed enrollment, progress, and notification for this student
        jdbcTemplate.update("INSERT INTO enrollments (id, student_id, course_id, source, status) VALUES (?, ?, ?, 'CODE', 'ACTIVE')",
                UUID.randomUUID(), disposableId, courseA1PublishedId);
        jdbcTemplate.update("INSERT INTO lesson_progress (student_id, lesson_id, last_position_sec, watched_sec, views_used) VALUES (?, ?, 120, 120, 1)",
                disposableId, lessonA1CompletedId);
        jdbcTemplate.update("INSERT INTO notifications (user_id, type, title, body) VALUES (?, 'INFO', 'تنبيه', 'رسالة')",
                disposableId);

        // 1. Teacher cannot call student self-deletion endpoint
        mockMvc.perform(delete("/api/v1/student/account")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new DeleteStudentAccountRequest(DEFAULT_PASSWORD, "test"))))
                .andExpect(status().isForbidden());

        // 2. Wrong password rejected with 401 SEC-004
        mockMvc.perform(delete("/api/v1/student/account")
                        .header("Authorization", "Bearer " + disposableToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new DeleteStudentAccountRequest("WrongPass!999", "test"))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SEC-004"));

        // 3. Valid password executes D-012 deletion & clears refresh cookie
        mockMvc.perform(post("/api/v1/student/account/delete")
                        .header("Authorization", "Bearer " + disposableToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new DeleteStudentAccountRequest(DEFAULT_PASSWORD, "تخرجت من الثانوية"))))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.SET_COOKIE, org.hamcrest.Matchers.containsString("Max-Age=0")))
                .andExpect(jsonPath("$.data.status").value("DELETED"));

        // 4. Old JWT is immediately evicted (401)
        mockMvc.perform(get("/api/v1/student/dashboard")
                        .header("Authorization", "Bearer " + disposableToken))
                .andExpect(status().isUnauthorized());

        // 5. Verify DB state: PII erased, personal tables purged, historical enrollment intact, audit written
        String storedPhone = jdbcTemplate.queryForObject("SELECT phone FROM users WHERE id = ?", String.class, disposableId);
        String storedName = jdbcTemplate.queryForObject("SELECT full_name FROM users WHERE id = ?", String.class, disposableId);
        String storedEmail = jdbcTemplate.queryForObject("SELECT email FROM users WHERE id = ?", String.class, disposableId);
        Integer profileCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM student_profiles WHERE user_id = ?", Integer.class, disposableId);
        Integer deviceCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM devices WHERE user_id = ?", Integer.class, disposableId);
        Integer progressCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM lesson_progress WHERE student_id = ?", Integer.class, disposableId);
        Integer notifCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM notifications WHERE user_id = ?", Integer.class, disposableId);
        Integer enrollmentCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM enrollments WHERE student_id = ?", Integer.class, disposableId);
        Integer deleteAuditCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE action = 'STUDENT_SELF_DELETED_ACCOUNT' AND entity_id = ?",
                Integer.class, disposableId.toString());

        assertThat(storedPhone).startsWith("del_");
        assertThat(storedName).isEqualTo("Deleted User");
        assertThat(storedEmail).isNull();
        assertThat(profileCount).isZero();
        assertThat(deviceCount).isZero();
        assertThat(progressCount).isZero();
        assertThat(notifCount).isZero();
        assertThat(enrollmentCount).isEqualTo(1);
        assertThat(deleteAuditCount).isNotNull().isGreaterThanOrEqualTo(1);
    }
}
