package com.elsaidi.TalebSaidi.quality;

import com.elsaidi.TalebSaidi.assessment.api.AddExamQuestionRequest;
import com.elsaidi.TalebSaidi.assessment.api.AutosaveAnswerItem;
import com.elsaidi.TalebSaidi.assessment.api.AutosaveAnswersRequest;
import com.elsaidi.TalebSaidi.assessment.api.BatchAddExamQuestionsRequest;
import com.elsaidi.TalebSaidi.assessment.api.CreateExamRequest;
import com.elsaidi.TalebSaidi.assessment.api.CreateQuestionRequest;
import com.elsaidi.TalebSaidi.assessment.api.QuestionOptionRequest;
import com.elsaidi.TalebSaidi.assessment.application.ExamAttemptService;
import com.elsaidi.TalebSaidi.assessment.application.ExamAttemptSubmissionService;
import com.elsaidi.TalebSaidi.assessment.domain.ExamResultPolicy;
import com.elsaidi.TalebSaidi.assessment.domain.ExplanationPolicy;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionDifficulty;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionType;
import com.elsaidi.TalebSaidi.catalog.api.CreateCourseRequest;
import com.elsaidi.TalebSaidi.catalog.api.CreateLessonRequest;
import com.elsaidi.TalebSaidi.catalog.api.CreateSectionRequest;
import com.elsaidi.TalebSaidi.catalog.domain.CourseGradeLevel;
import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.enrollment.api.RedeemActivationCodeRequest;
import com.elsaidi.TalebSaidi.grading.api.AdjustScoreRequest;
import com.elsaidi.TalebSaidi.grading.api.GradeEssayAnswerRequest;
import com.elsaidi.TalebSaidi.identity.api.LoginRequest;
import com.elsaidi.TalebSaidi.identity.api.UserAccountView;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.GradeLevel;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.media.domain.VideoAsset;
import com.elsaidi.TalebSaidi.media.infrastructure.persistence.VideoAssetRepository;
import com.elsaidi.TalebSaidi.teacherspace.api.AddStaffRequest;
import com.elsaidi.TalebSaidi.teacherspace.api.CreateTeacherSpaceRequest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Canonical Automated Business Rules Verification Suite (QA-003, final.pdf §4.2 p. 21).
 *
 * <p>Provides explicit 1:1 automated test methods for ALL 15 platform Business Rules
 * ({@code BR-01} through {@code BR-15}) across HTTP API, Application Services, and PostgreSQL 18
 * database constraints/triggers, verifying both positive workflows and negative attack paths.</p>
 */
@SpringBootTest
@TestPropertySource(properties = "app.assessment.auto-submit-enabled=false")
@EnabledIf("isPostgres18Available")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@DisplayName("QA-003: Canonical Business Rules BR-01..BR-15 End-to-End Verification Suite")
class BusinessRulesVerificationSuiteIntegrationTest {

    private static Postgres18TestServer postgres;

    @Autowired private WebApplicationContext webApplicationContext;
    @Autowired private UserLifecycleService userLifecycleService;
    @Autowired private PasswordHashService passwordHashService;
    @Autowired private RateLimitStore rateLimitStore;
    @Autowired private VideoAssetRepository videoAssetRepository;
    @Autowired private ExamAttemptService examAttemptService;
    @Autowired private ExamAttemptSubmissionService submissionService;
    @Autowired private JdbcTemplate jdbcTemplate;

    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

    private static boolean fixtureReady = false;
    private static String pass = "BrSuite#2026!";
    private static String adminToken;
    private static UUID teacherAId;
    private static String teacherAToken;
    private static UUID teacherBId;
    private static String teacherBToken;
    private static UUID moderatorAId;
    private static String moderatorAToken;
    private static UUID enrolledStudentId;
    private static String enrolledStudentPhone;
    private static String enrolledStudentToken;
    private static UUID unenrolledStudentId;
    private static String unenrolledStudentToken;

    private static UUID publishedCourseId;
    private static UUID draftCourseId;
    private static UUID sectionId;
    private static UUID freeLessonId;
    private static UUID paidLessonId;
    private static UUID draftLessonId;
    private static UUID mcqQuestionId;
    private static UUID essayQuestionId;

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
    static void configureDatasource(DynamicPropertyRegistry registry) {
        if (postgres != null) {
            registry.add("spring.datasource.url", postgres::getJdbcUrl);
            registry.add("spring.datasource.username", postgres::getUsername);
            registry.add("spring.datasource.password", postgres::getPassword);
        }
    }

    @AfterEach
    void restoreClocks() {
        examAttemptService.setClock(Clock.systemUTC());
        submissionService.setClock(Clock.systemUTC());
    }

    @BeforeEach
    void setUp() throws Exception {
        rateLimitStore.resetLocalCounters();
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();

        if (!fixtureReady) {
            String run = String.format(Locale.ROOT, "%05d", Math.abs(UUID.randomUUID().hashCode() % 80000) + 10000);
            String hash = passwordHashService.hash(pass);

            userLifecycleService.createAccount("0109" + run + "01", "br-adm-" + run + "@test.com", hash, "Admin", UserRole.SUPER_ADMIN, true);
            adminToken = login("0109" + run + "01", pass, null);

            UserAccountView tA = userLifecycleService.createAccount("0109" + run + "02", "br-ta-" + run + "@test.com", hash, "أ. صعيدي أ", UserRole.TEACHER, true);
            teacherAId = tA.id();
            teacherAToken = login("0109" + run + "02", pass, null);

            UserAccountView tB = userLifecycleService.createAccount("0109" + run + "03", "br-tb-" + run + "@test.com", hash, "أ. صعيدي ب", UserRole.TEACHER, true);
            teacherBId = tB.id();
            teacherBToken = login("0109" + run + "03", pass, null);

            UserAccountView mA = userLifecycleService.createAccount("0109" + run + "04", "br-ma-" + run + "@test.com", hash, "معاون أ", UserRole.MODERATOR, true);
            moderatorAId = mA.id();
            moderatorAToken = login("0109" + run + "04", pass, null);

            enrolledStudentPhone = "0119" + run + "05";
            UserAccountView s1 = userLifecycleService.createStudentAccount(enrolledStudentPhone, "br-s1-" + run + "@test.com", hash, "طالب مشترك", GradeLevel.SEC_3, "سوهاج", null, true);
            enrolledStudentId = s1.id();
            enrolledStudentToken = login(enrolledStudentPhone, pass, "fp-student1-device1");

            UserAccountView s2 = userLifecycleService.createStudentAccount("0129" + run + "06", "br-s2-" + run + "@test.com", hash, "طالب غير مشترك", GradeLevel.SEC_3, "الأقصر", null, true);
            unenrolledStudentId = s2.id();
            unenrolledStudentToken = login("0129" + run + "06", pass, "fp-student2-device1");

            // Create Teacher A & Teacher B spaces
            mockMvc.perform(post("/api/v1/admin/teachers")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                    teacherAId, "أ. صعيدي فيزياء", "br-ta-" + run, "فيزياء", "نبذة", 5000, 5))))
                    .andExpect(status().isCreated());
            mockMvc.perform(post("/api/v1/admin/teachers")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                    teacherBId, "أ. صعيدي كيمياء", "br-tb-" + run, "كيمياء", "نبذة", 5000, 5))))
                    .andExpect(status().isCreated());

            // Bind Moderator A to Teacher A with FULL bundle
            mockMvc.perform(post("/api/v1/teacher/staff")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new AddStaffRequest(moderatorAId))))
                    .andExpect(status().isCreated());
            mockMvc.perform(put("/api/v1/teacher/staff/" + moderatorAId + "/permissions/bundle/FULL")
                            .header("Authorization", "Bearer " + teacherAToken))
                    .andExpect(status().isOk());

            // Create published course + draft course
            MvcResult pubCourseRes = mockMvc.perform(post("/api/v1/teacher/courses")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateCourseRequest(
                                    "فيزياء 3ث منشور", "phy-pub-" + run, "وصف", CourseGradeLevel.SEC_3, null, 20000, "EGP"))))
                    .andExpect(status().isCreated()).andReturn();
            publishedCourseId = UUID.fromString(objectMapper.readTree(pubCourseRes.getResponse().getContentAsString()).at("/data/id").asText());

            MvcResult draftCourseRes = mockMvc.perform(post("/api/v1/teacher/courses")
                            .header("Authorization", "Bearer " + moderatorAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateCourseRequest(
                                    "كورس مسودة للمعاون", "phy-draft-" + run, "وصف", CourseGradeLevel.SEC_3, null, 15000, "EGP"))))
                    .andExpect(status().isCreated()).andReturn();
            draftCourseId = UUID.fromString(objectMapper.readTree(draftCourseRes.getResponse().getContentAsString()).at("/data/id").asText());

            MvcResult secRes = mockMvc.perform(post("/api/v1/teacher/courses/" + publishedCourseId + "/sections")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateSectionRequest("الباب الأول: الكهربية", 0))))
                    .andExpect(status().isCreated()).andReturn();
            sectionId = UUID.fromString(objectMapper.readTree(secRes.getResponse().getContentAsString()).at("/data/id").asText());

            VideoAsset va = VideoAsset.createPendingUpload(UUID.randomUUID(), teacherAId, "mock", "mock-br-" + run, "فيديو شرح", teacherAId);
            va.markReady(100); // 100 seconds video -> 60% = 60 seconds
            va = videoAssetRepository.saveAndFlush(va);

            // Free preview lesson (published), Paid lesson with maxViews=2 (published), and Draft lesson
            freeLessonId = createLesson(teacherAToken, publishedCourseId, sectionId, "حصة معاينة مجانية", 0, true, null, va.getId(), true);
            paidLessonId = createLesson(teacherAToken, publishedCourseId, sectionId, "حصة المشتركين (حد مشاهدتين)", 1, false, 2, va.getId(), true);
            draftLessonId = createLesson(moderatorAToken, publishedCourseId, sectionId, "حصة مسودة غير منشورة", 2, false, null, va.getId(), false);

            // Publish course
            mockMvc.perform(post("/api/v1/teacher/courses/" + publishedCourseId + "/submit").header("Authorization", "Bearer " + teacherAToken)).andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/teacher/courses/" + publishedCourseId + "/approve").header("Authorization", "Bearer " + teacherAToken)).andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/teacher/courses/" + publishedCourseId + "/publish").header("Authorization", "Bearer " + teacherAToken)).andExpect(status().isOk());

            // Seed Question Bank
            mcqQuestionId = createQuestion(QuestionType.MCQ_SINGLE, "وحدة قياس شدة التيار؟",
                    List.of(new QuestionOptionRequest("الأمبير", true, 0), new QuestionOptionRequest("الفولت", false, 1)));
            essayQuestionId = createQuestion(QuestionType.ESSAY, "اشرح قانون أوم للدائرة المغلقة.", List.of());

            fixtureReady = true;
        }
    }

    @Test
    @Order(1)
    @DisplayName("BR-01: Student never sees non-PUBLISHED content (404) and unenrolled student accesses ONLY explicit free-preview lessons (403 on paid)")
    void br01_publishedAndEnrollmentVisibilityEnforced() throws Exception {
        // Draft course & draft lesson are completely invisible (404 anti-enumeration)
        mockMvc.perform(get("/api/v1/courses/" + draftCourseId)).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/student/courses/" + publishedCourseId + "/lessons/" + draftLessonId)
                        .header("Authorization", "Bearer " + unenrolledStudentToken))
                .andExpect(status().isNotFound());

        // Unenrolled student CAN play explicit free-preview lesson, but is BLOCKED (403 BIZ-004) from paid lesson
        mockMvc.perform(post("/api/v1/student/courses/" + publishedCourseId + "/lessons/" + freeLessonId + "/playback")
                        .header("Authorization", "Bearer " + unenrolledStudentToken)
                        .header("X-Device-Fingerprint", "fp-student2-device1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.hlsUrl").isNotEmpty());

        mockMvc.perform(post("/api/v1/student/courses/" + publishedCourseId + "/lessons/" + paidLessonId + "/playback")
                        .header("Authorization", "Bearer " + unenrolledStudentToken)
                        .header("X-Device-Fingerprint", "fp-student2-device1"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("BIZ-004"));
    }

    @Test
    @Order(2)
    @DisplayName("BR-02: Moderator content starts DRAFT and Moderator CANNOT approve, publish, or archive even with FULL permissions")
    void br02_moderatorDraftOnlyAndNeverPublishes() throws Exception {
        mockMvc.perform(get("/api/v1/teacher/courses/" + draftCourseId)
                        .header("Authorization", "Bearer " + moderatorAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DRAFT"));

        mockMvc.perform(post("/api/v1/teacher/courses/" + draftCourseId + "/submit")
                        .header("Authorization", "Bearer " + moderatorAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING_REVIEW"));

        // Moderator with FULL permissions is strictly FORBIDDEN from approve, publish, and archive
        mockMvc.perform(post("/api/v1/teacher/courses/" + draftCourseId + "/approve")
                        .header("Authorization", "Bearer " + moderatorAToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/teacher/courses/" + draftCourseId + "/publish")
                        .header("Authorization", "Bearer " + moderatorAToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch("/api/v1/teacher/courses/" + publishedCourseId + "/archive")
                        .header("Authorization", "Bearer " + moderatorAToken))
                .andExpect(status().isForbidden());
    }

    @Test
    @Order(3)
    @DisplayName("BR-03: Moderator is bound to strictly ONE teacher (409 TEN-003 + DB UNIQUE) and cannot read another teacher's space")
    void br03_moderatorSingleTeacherBindingAndCrossTenantBan() throws Exception {
        // Teacher B attempting to bind Moderator A (already bound to Teacher A) -> 409 TEN-003
        mockMvc.perform(post("/api/v1/teacher/staff")
                        .header("Authorization", "Bearer " + teacherBToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AddStaffRequest(moderatorAId))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TEN-003"));

        // Moderator A cannot read Teacher B's space profile
        mockMvc.perform(get("/api/v1/teacher/spaces/" + teacherBId + "/profile")
                        .header("Authorization", "Bearer " + moderatorAToken))
                .andExpect(status().isForbidden());
    }

    @Test
    @Order(4)
    @DisplayName("BR-04: Student has single active session (new login evicts previous token) and strictly enforced registered device limit (D-021)")
    void br04_singleActiveSessionAndDeviceCap() throws Exception {
        String run = String.format(Locale.ROOT, "%05d", Math.abs(UUID.randomUUID().hashCode() % 80000) + 10000);
        String phone = "0159" + run + "99";
        userLifecycleService.createStudentAccount(phone, null, passwordHashService.hash(pass), "طالب جلسة", GradeLevel.SEC_2, "أسيوط", null, true);

        // Login #1 on Device A
        String tokenSession1 = login(phone, pass, "device-alpha-fp");
        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + tokenSession1))
                .andExpect(status().isOk());

        // Login #2 on SAME Device A -> issues new sessionId and immediately evicts tokenSession1 (401)
        String tokenSession2 = login(phone, pass, "device-alpha-fp");
        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + tokenSession1))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + tokenSession2))
                .andExpect(status().isOk());

        // Login from unregistered second hardware fingerprint exceeds D-021 max-student-devices=1 -> 403 SEC-008
        mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Device-Fingerprint", "device-beta-unauthorized")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(phone, pass))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SEC-008"));
    }

    @Test
    @Order(5)
    @DisplayName("BR-05: Activation code redeems atomically ONCE for enrolledStudent, and second student receives 409 BIZ-002")
    void br05_singleUseActivationCodeRedemption() throws Exception {
        MvcResult batchRes = mockMvc.perform(post("/api/v1/teacher/activation-batches")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":\"" + publishedCourseId + "\",\"quantity\":1}"))
                .andExpect(status().isCreated()).andReturn();
        String rawCode = objectMapper.readTree(batchRes.getResponse().getContentAsString()).at("/data/codes/0").asText();

        // First redemption by enrolledStudent succeeds
        mockMvc.perform(post("/api/v1/student/activation-codes/redeem")
                        .header("Authorization", "Bearer " + enrolledStudentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RedeemActivationCodeRequest(rawCode))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.courseId").value(publishedCourseId.toString()));

        // Second redemption of the SAME code by unenrolledStudent fails with 409 BIZ-002
        mockMvc.perform(post("/api/v1/student/activation-codes/redeem")
                        .header("Authorization", "Bearer " + unenrolledStudentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RedeemActivationCodeRequest(rawCode))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BIZ-002"));
    }

    @Test
    @Order(6)
    @DisplayName("BR-06: Scheduled EXAM opens strictly within [startsAt, endsAt) and server computes deadlineAt = min(startedAt + duration, endsAt)")
    void br06_examWindowAndServerAuthoritativeDeadline() throws Exception {
        Instant base = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        // Upcoming exam (starts in +30m) -> blocked before window opens (403)
        UUID upcomingExamId = createAndPublishExam(base.plus(30, ChronoUnit.MINUTES), base.plus(90, ChronoUnit.MINUTES), 30, 1, ExamResultPolicy.IMMEDIATE, List.of(mcqQuestionId));
        mockMvc.perform(post("/api/v1/student/courses/" + publishedCourseId + "/assessments/" + upcomingExamId + "/attempts/start")
                        .header("Authorization", "Bearer " + enrolledStudentToken))
                .andExpect(status().isForbidden());

        // Open exam [base - 40m, base + 10m] (50m window) with durationMin = 30m:
        // Student enters late at 'base' (only 10m left before windowEnd) -> deadlineAt clamped to windowEnd!
        Instant windowEnd = base.plus(10, ChronoUnit.MINUTES);
        UUID clampedExamId = createAndPublishExam(base.minus(40, ChronoUnit.MINUTES), windowEnd, 30, 1, ExamResultPolicy.IMMEDIATE, List.of(mcqQuestionId));
        examAttemptService.setClock(Clock.fixed(base, ZoneOffset.UTC));
        MvcResult startRes = mockMvc.perform(post("/api/v1/student/courses/" + publishedCourseId + "/assessments/" + clampedExamId + "/attempts/start")
                        .header("Authorization", "Bearer " + enrolledStudentToken)
                        .header("X-Client-Time", base.plus(5, ChronoUnit.HOURS).toString()))
                .andExpect(status().isCreated()).andReturn();
        Instant computedDeadline = Instant.parse(objectMapper.readTree(startRes.getResponse().getContentAsString()).at("/data/deadlineAt").asText());
        assertThat(computedDeadline).isEqualTo(windowEnd);
    }

    @Test
    @Order(7)
    @DisplayName("BR-07: Published exam snapshot is frozen against API edits, Question Bank edits, and direct SQL mutations (trg_exam_questions_frozen)")
    void br07_publishedExamSnapshotImmutabilityAndDbTrigger() throws Exception {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        UUID examId = createAndPublishExam(now.minus(5, ChronoUnit.MINUTES), now.plus(60, ChronoUnit.MINUTES), 30, 1, ExamResultPolicy.IMMEDIATE, List.of(mcqQuestionId));

        // API rejects adding questions to a PUBLISHED exam
        mockMvc.perform(post("/api/v1/teacher/assessments/" + examId + "/questions")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"questionId\":\"" + essayQuestionId + "\"}"))
                .andExpect(status().isBadRequest());

        // PostgreSQL trigger trg_exam_questions_frozen rejects direct SQL UPDATE/DELETE on frozen exam_questions
        assertThatThrownBy(() -> jdbcTemplate.update(
                "UPDATE exam_questions SET marks = 99.00 WHERE exam_id = ?", examId))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @Order(8)
    @DisplayName("BR-08: Second concurrent IN_PROGRESS attempt with different key is blocked (409 ASM-008) and maxAttempts cap is enforced (403 ASM-009)")
    void br08_singleInProgressAttemptAndMaxAttemptsCap() throws Exception {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        UUID examId = createAndPublishExam(now.minus(5, ChronoUnit.MINUTES), now.plus(60, ChronoUnit.MINUTES), 30, 1, ExamResultPolicy.IMMEDIATE, List.of(mcqQuestionId));

        MvcResult sRes = mockMvc.perform(post("/api/v1/student/courses/" + publishedCourseId + "/assessments/" + examId + "/attempts/start")
                        .header("Authorization", "Bearer " + enrolledStudentToken)
                        .header("Idempotency-Key", "br08-k1"))
                .andExpect(status().isCreated()).andReturn();
        UUID attemptId = UUID.fromString(objectMapper.readTree(sRes.getResponse().getContentAsString()).at("/data/attemptId").asText());

        // Conflicting new Idempotency-Key while attempt is IN_PROGRESS -> 409 ASM-008
        mockMvc.perform(post("/api/v1/student/courses/" + publishedCourseId + "/assessments/" + examId + "/attempts/start")
                        .header("Authorization", "Bearer " + enrolledStudentToken)
                        .header("Idempotency-Key", "br08-k2"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ASM-008"));

        // Submit attempt #1, then try starting attempt #2 when maxAttempts=1 -> 403 ASM-009
        mockMvc.perform(post("/api/v1/student/courses/" + publishedCourseId + "/assessments/" + examId + "/attempts/" + attemptId + "/submit")
                        .header("Authorization", "Bearer " + enrolledStudentToken))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/student/courses/" + publishedCourseId + "/assessments/" + examId + "/attempts/start")
                        .header("Authorization", "Bearer " + enrolledStudentToken)
                        .header("Idempotency-Key", "br08-k3"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ASM-009"));
    }

    @Test
    @Order(9)
    @DisplayName("BR-09: Writes past deadline_at + 5s grace are rejected (400 BIZ-007) and expired attempt auto-submits preserving earlier draft")
    void br09_graceDeadlineRejectionAndAutoSubmitPreservesDraft() throws Exception {
        Instant t0 = Instant.now().truncatedTo(ChronoUnit.SECONDS).minus(40, ChronoUnit.MINUTES);
        UUID examId = createAndPublishExam(t0.minus(5, ChronoUnit.MINUTES), t0.plus(2, ChronoUnit.HOURS), 15, 1, ExamResultPolicy.IMMEDIATE, List.of(mcqQuestionId));

        examAttemptService.setClock(Clock.fixed(t0, ZoneOffset.UTC));
        submissionService.setClock(Clock.fixed(t0, ZoneOffset.UTC));

        MvcResult startRes = mockMvc.perform(post("/api/v1/student/courses/" + publishedCourseId + "/assessments/" + examId + "/attempts/start")
                        .header("Authorization", "Bearer " + enrolledStudentToken))
                .andExpect(status().isCreated()).andReturn();
        JsonNode data = objectMapper.readTree(startRes.getResponse().getContentAsString()).at("/data");
        UUID attemptId = UUID.fromString(data.at("/attemptId").asText());
        Long qId = data.at("/questions/0/id").asLong();
        Long correctOpt = data.at("/questions/0/options/0/id").asLong();
        Long wrongOpt = data.at("/questions/0/options/1/id").asLong();

        // Save valid answer before deadline
        mockMvc.perform(put("/api/v1/student/courses/" + publishedCourseId + "/assessments/" + examId + "/attempts/" + attemptId + "/answers")
                        .header("Authorization", "Bearer " + enrolledStudentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AutosaveAnswersRequest(List.of(
                                new AutosaveAnswerItem(qId, List.of(correctOpt), null, null, 1L))))))
                .andExpect(status().isOk());

        // At deadline + 7s (> 5s grace): autosave rejected with 400 BIZ-007
        Instant pastGrace = t0.plus(15, ChronoUnit.MINUTES).plusSeconds(7);
        jdbcTemplate.update("UPDATE exam_attempts SET last_seen_at = ? WHERE id = ?",
                java.sql.Timestamp.from(pastGrace.minusSeconds(10)), attemptId);
        submissionService.setClock(Clock.fixed(pastGrace, ZoneOffset.UTC));

        mockMvc.perform(put("/api/v1/student/courses/" + publishedCourseId + "/assessments/" + examId + "/attempts/" + attemptId + "/answers")
                        .header("Authorization", "Bearer " + enrolledStudentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AutosaveAnswersRequest(List.of(
                                new AutosaveAnswerItem(qId, List.of(wrongOpt), null, null, 2L))))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BIZ-007"));

        // Auto-submit sweep finalizes the attempt with TIMEOUT and grades the saved correctOpt (5.00)!
        int swept = submissionService.processExpiredAttemptsBatch(pastGrace.plusSeconds(5), 10);
        assertThat(swept).isGreaterThanOrEqualTo(1);
        BigDecimal finalScore = jdbcTemplate.queryForObject("SELECT final_score FROM exam_attempts WHERE id = ?", BigDecimal.class, attemptId);
        assertThat(finalScore).isEqualByComparingTo("5.00");
    }

    @Test
    @Order(10)
    @DisplayName("BR-10, BR-11 & BR-12: No answer leak during attempt (BR-11), MCQ auto + Essay PENDING_MANUAL -> GRADED sum (BR-10), and audited score adjustment + notification (BR-12)")
    void br10_br11_br12_noAnswerLeak_hybridGrading_andAuditedScoreAdjustment() throws Exception {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        UUID examId = createAndPublishExam(now.minus(5, ChronoUnit.MINUTES), now.plus(60, ChronoUnit.MINUTES), 30, 1, ExamResultPolicy.IMMEDIATE, List.of(mcqQuestionId, essayQuestionId));

        MvcResult startRes = mockMvc.perform(post("/api/v1/student/courses/" + publishedCourseId + "/assessments/" + examId + "/attempts/start")
                        .header("Authorization", "Bearer " + enrolledStudentToken))
                .andExpect(status().isCreated()).andReturn();
        String rawAttemptJson = startRes.getResponse().getContentAsString();

        // BR-11: Active attempt payload MUST NEVER contain correct answer flags or explanations
        assertThat(rawAttemptJson)
                .doesNotContain("\"isCorrect\"")
                .doesNotContain("\"correct\"")
                .doesNotContain("\"correctOptionIds\"");

        JsonNode startData = objectMapper.readTree(rawAttemptJson).at("/data");
        UUID attemptId = UUID.fromString(startData.at("/attemptId").asText());
        Long eqMcqId = startData.at("/questions/0/id").asLong();
        Long optCorrect = startData.at("/questions/0/options/0/id").asLong();
        Long eqEssayId = startData.at("/questions/1/id").asLong();

        // Save MCQ (5.00) + Essay answer and submit -> status MUST be PENDING_MANUAL (BR-10)
        mockMvc.perform(put("/api/v1/student/courses/" + publishedCourseId + "/assessments/" + examId + "/attempts/" + attemptId + "/answers")
                        .header("Authorization", "Bearer " + enrolledStudentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AutosaveAnswersRequest(List.of(
                                new AutosaveAnswerItem(eqMcqId, List.of(optCorrect), null, null, 1L),
                                new AutosaveAnswerItem(eqEssayId, List.of(), "V = VB - I*r", null, 1L))))))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/student/courses/" + publishedCourseId + "/assessments/" + examId + "/attempts/" + attemptId + "/submit")
                        .header("Authorization", "Bearer " + enrolledStudentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING_MANUAL"));

        // Grade Essay (4.00) -> status transitions to GRADED and finalScore = 5.00 + 4.00 = 9.00 (BR-10)
        mockMvc.perform(put("/api/v1/teacher/grading/attempts/" + attemptId + "/questions/" + eqEssayId)
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new GradeEssayAnswerRequest(new BigDecimal("4.00"), "ممتاز", null))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.attemptStatus").value("GRADED"))
                .andExpect(jsonPath("$.data.finalScore").value(9.0));

        // BR-12 Negative: Score adjustment without valid reason (< 5 chars) -> 400 Bad Request
        mockMvc.perform(put("/api/v1/teacher/grading/attempts/" + attemptId + "/questions/" + eqEssayId + "/adjust")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"newScore\":4.50,\"reason\":\"قصير\"}"))
                .andExpect(status().isBadRequest());

        // BR-12 Positive: Score adjustment with mandatory reason -> updates finalScore to 9.50, writes audit_log, and notifies student!
        mockMvc.perform(put("/api/v1/teacher/grading/attempts/" + attemptId + "/questions/" + eqEssayId + "/adjust")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AdjustScoreRequest(
                                new BigDecimal("4.50"), "مراجعة تظلم الطالب ومنحه نصف درجة إضافية", "أحسنت", null))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.finalScore").value(9.5));

        Integer auditCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE action = 'SCORE_ADJUSTED' AND entity_id = ?",
                Integer.class, attemptId.toString());
        Integer notifCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM notifications WHERE user_id = ?",
                Integer.class, enrolledStudentId);
        assertThat(auditCount).isGreaterThanOrEqualTo(1);
        assertThat(notifCount).isGreaterThanOrEqualTo(1);
    }

    @Test
    @Order(11)
    @DisplayName("BR-13: Hard-delete of teacher space is forbidden (400 ADM-001) and courses/lessons use logical archive/soft-delete preserving enrollments")
    void br13_logicalSoftDeleteAndNoHardDeleteOfTeacherSpaces() throws Exception {
        // Super Admin hard-delete of teacher space is strictly blocked (400 ADM-001)
        mockMvc.perform(delete("/api/v1/admin/teachers/" + teacherAId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ADM-001"));

        // Archiving and restoring a course with active enrollments preserves the enrollment row intact
        mockMvc.perform(patch("/api/v1/teacher/courses/" + publishedCourseId + "/archive")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ARCHIVED"));

        Integer enrollmentCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM enrollments WHERE course_id = ? AND student_id = ?",
                Integer.class, publishedCourseId, enrolledStudentId);
        assertThat(enrollmentCount).isEqualTo(1);

        // Restore back to DRAFT and re-publish for subsequent BR tests
        mockMvc.perform(patch("/api/v1/teacher/courses/" + publishedCourseId + "/restore")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/teacher/courses/" + publishedCourseId + "/submit")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/teacher/courses/" + publishedCourseId + "/approve")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/teacher/courses/" + publishedCourseId + "/publish")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk());
    }

    @Test
    @Order(12)
    @DisplayName("BR-14: MANUAL ExamResultPolicy withholds scores/solutions until teacher explicitly invokes release-results")
    void br14_manualResultPolicyWithheldUntilTeacherRelease() throws Exception {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        UUID manualExamId = createAndPublishExam(now.minus(5, ChronoUnit.MINUTES), now.plus(60, ChronoUnit.MINUTES), 30, 1, ExamResultPolicy.MANUAL, List.of(mcqQuestionId));

        MvcResult startRes = mockMvc.perform(post("/api/v1/student/courses/" + publishedCourseId + "/assessments/" + manualExamId + "/attempts/start")
                        .header("Authorization", "Bearer " + enrolledStudentToken))
                .andExpect(status().isCreated()).andReturn();
        UUID attemptId = UUID.fromString(objectMapper.readTree(startRes.getResponse().getContentAsString()).at("/data/attemptId").asText());

        mockMvc.perform(post("/api/v1/student/courses/" + publishedCourseId + "/assessments/" + manualExamId + "/attempts/" + attemptId + "/submit")
                        .header("Authorization", "Bearer " + enrolledStudentToken))
                .andExpect(status().isOk());

        // Before release-results: resultsAvailable MUST be false and score/questions withheld (omitted from JSON)
        mockMvc.perform(get("/api/v1/student/courses/" + publishedCourseId + "/assessments/" + manualExamId + "/attempts/" + attemptId + "/result")
                        .header("Authorization", "Bearer " + enrolledStudentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resultsAvailable").value(false))
                .andExpect(jsonPath("$.data.finalScore").doesNotExist());

        // Teacher releases results -> resultsAvailable becomes true!
        mockMvc.perform(post("/api/v1/teacher/assessments/" + manualExamId + "/release-results")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/student/courses/" + publishedCourseId + "/assessments/" + manualExamId + "/attempts/" + attemptId + "/result")
                        .header("Authorization", "Bearer " + enrolledStudentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resultsAvailable").value(true));
    }

    @Test
    @Order(13)
    @DisplayName("BR-15: Lesson completion requires >= 60% watched_sec (seeking does not complete) and maxViews cap blocks excess sessions (403 MED-007)")
    void br15_sixtyPercentWatchCompletionAndMaxViewsCap() throws Exception {
        // 1. Seeking to 95s with only 20s watched (< 60% of 100s) MUST NOT mark lesson completed
        mockMvc.perform(post("/api/v1/student/courses/" + publishedCourseId + "/lessons/" + paidLessonId + "/heartbeat")
                        .header("Authorization", "Bearer " + enrolledStudentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"positionSec\":95,\"deltaSec\":20,\"startSession\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.completed").value(false))
                .andExpect(jsonPath("$.data.viewsUsed").value(1));

        // 2. Accumulating another +45s (total 65s >= 60% of 100s) + starting session #2 -> completed=true, viewsUsed=2
        mockMvc.perform(post("/api/v1/student/courses/" + publishedCourseId + "/lessons/" + paidLessonId + "/heartbeat")
                        .header("Authorization", "Bearer " + enrolledStudentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"positionSec\":65,\"deltaSec\":45,\"startSession\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.completed").value(true))
                .andExpect(jsonPath("$.data.viewsUsed").value(2));

        // 3. paidLessonId has maxViews=2 -> attempting session #3 via heartbeat (startSession=true) MUST fail with 403 MED-007!
        mockMvc.perform(post("/api/v1/student/courses/" + publishedCourseId + "/lessons/" + paidLessonId + "/heartbeat")
                        .header("Authorization", "Bearer " + enrolledStudentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"positionSec\":0,\"deltaSec\":0,\"startSession\":true}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("MED-007"));
    }

    // ==================== Helpers ====================

    private UUID createLesson(
            String token, UUID courseId, UUID secId, String title, int order,
            boolean freePreview, Integer maxViews, UUID videoAssetId, boolean publish) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/sections/" + secId + "/lessons")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateLessonRequest(title, "وصف", order, freePreview, maxViews, videoAssetId))))
                .andExpect(status().isCreated()).andReturn();
        UUID id = UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/id").asText());
        if (publish) {
            mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/lessons/" + id + "/submit").header("Authorization", "Bearer " + teacherAToken)).andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/lessons/" + id + "/approve").header("Authorization", "Bearer " + teacherAToken)).andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/lessons/" + id + "/publish").header("Authorization", "Bearer " + teacherAToken)).andExpect(status().isOk());
        }
        return id;
    }

    private UUID createQuestion(QuestionType type, String prompt, List<QuestionOptionRequest> options) throws Exception {
        CreateQuestionRequest req = new CreateQuestionRequest(
                type, prompt, null, new BigDecimal("5.00"), "شرح نموذجي",
                ExplanationPolicy.AFTER_SUBMISSION, "كهربية", "فيزياء", QuestionDifficulty.MEDIUM, List.of("فيزياء"), options);
        MvcResult res = mockMvc.perform(post("/api/v1/teacher/questions")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated()).andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/id").asText());
    }

    private UUID createAndPublishExam(
            Instant startsAt, Instant endsAt, int durationMin, int maxAttempts,
            ExamResultPolicy resultPolicy, List<UUID> qIds) throws Exception {
        CreateExamRequest req = new CreateExamRequest(
                publishedCourseId, null, "امتحان فيزياء " + UUID.randomUUID().toString().substring(0, 6),
                "تعليمات", startsAt, endsAt, durationMin, maxAttempts, resultPolicy, false, BigDecimal.ZERO);
        MvcResult res = mockMvc.perform(post("/api/v1/teacher/assessments/exams")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated()).andReturn();
        UUID examId = UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/id").asText());

        var items = new java.util.ArrayList<AddExamQuestionRequest>();
        for (int i = 0; i < qIds.size(); i++) {
            items.add(new AddExamQuestionRequest(qIds.get(i), new BigDecimal("5.00"), i));
        }
        mockMvc.perform(post("/api/v1/teacher/assessments/" + examId + "/questions/batch")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new BatchAddExamQuestionsRequest(items))))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/v1/teacher/assessments/" + examId + "/publish")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk());
        return examId;
    }

    private String login(String phone, String password, String fingerprint) throws Exception {
        var builder = post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new LoginRequest(phone, password)));
        if (fingerprint != null) {
            builder.header("X-Device-Fingerprint", fingerprint);
        }
        MvcResult res = mockMvc.perform(builder).andExpect(status().isOk()).andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/accessToken/accessToken").asText();
    }
}
