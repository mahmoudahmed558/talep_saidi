package com.elsaidi.TalebSaidi.quality;

import com.elsaidi.TalebSaidi.assessment.api.AddExamQuestionRequest;
import com.elsaidi.TalebSaidi.assessment.api.AutosaveAnswerItem;
import com.elsaidi.TalebSaidi.assessment.api.AutosaveAnswersRequest;
import com.elsaidi.TalebSaidi.assessment.api.BatchAddExamQuestionsRequest;
import com.elsaidi.TalebSaidi.assessment.api.CreateExamRequest;
import com.elsaidi.TalebSaidi.assessment.api.CreateQuestionRequest;
import com.elsaidi.TalebSaidi.assessment.api.QuestionOptionRequest;
import com.elsaidi.TalebSaidi.assessment.domain.ExamResultPolicy;
import com.elsaidi.TalebSaidi.assessment.domain.ExplanationPolicy;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionDifficulty;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionType;
import com.elsaidi.TalebSaidi.catalog.api.CreateCourseRequest;
import com.elsaidi.TalebSaidi.catalog.api.CreateLessonAttachmentRequest;
import com.elsaidi.TalebSaidi.catalog.api.CreateLessonRequest;
import com.elsaidi.TalebSaidi.catalog.api.CreateSectionRequest;
import com.elsaidi.TalebSaidi.catalog.domain.CourseGradeLevel;
import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.enrollment.api.CreateActivationCodeBatchRequest;
import com.elsaidi.TalebSaidi.enrollment.api.RedeemActivationCodeRequest;
import com.elsaidi.TalebSaidi.grading.api.GradeEssayAnswerRequest;
import com.elsaidi.TalebSaidi.identity.api.LoginRequest;
import com.elsaidi.TalebSaidi.identity.api.SupportActionReasonRequest;
import com.elsaidi.TalebSaidi.identity.api.UserAccountView;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.GradeLevel;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.media.domain.VideoAsset;
import com.elsaidi.TalebSaidi.media.infrastructure.persistence.VideoAssetRepository;
import com.elsaidi.TalebSaidi.platform.domain.CohortExpansionGateEvaluator;
import com.elsaidi.TalebSaidi.platform.domain.CohortExpansionGateEvaluator.CohortTelemetrySnapshot;
import com.elsaidi.TalebSaidi.platform.domain.CohortExpansionGateEvaluator.GateDecision;
import com.elsaidi.TalebSaidi.platform.domain.CohortExpansionGateEvaluator.PilotPreFlightInput;
import com.elsaidi.TalebSaidi.teacherspace.api.AddStaffRequest;
import com.elsaidi.TalebSaidi.teacherspace.api.CreateTeacherSpaceRequest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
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
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Wave 9 Final MVP Closure Verification Suite:
 * <ul>
 *   <li>{@code QA-015}: End-to-End Multi-Persona UAT Journey across Super Admin, Teacher, Moderator,
 *       Support, and a 25-Student Upper Egypt Pilot Cohort on PostgreSQL 18.</li>
 *   <li>{@code REL-001}: Automated Go-Live Readiness & Security Checklist Audit (final.pdf pp. 95 & 143).</li>
 *   <li>{@code REL-002 & REL-003}: Controlled Pilot Pre-Flight & 72-Hour Cohort Expansion Gate Policy.</li>
 * </ul>
 */
@SpringBootTest
@TestPropertySource(properties = "app.assessment.auto-submit-enabled=false")
@EnabledIf("isPostgres18Available")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@DisplayName("Wave 9 (QA-015 + REL-001..003): Golden Multi-Persona UAT, Go-Live Audit & Cohort Expansion Gate")
class EndToEndUatAndReleaseGateIntegrationTest {

    private static final int PILOT_COHORT_SIZE = 25;
    private static final String[] UPPER_EGYPT_GOVERNORATES = {
            "أسيوط", "سوهاج", "قنا", "الأقصر", "أسوان", "المنيا"
    };

    private static Postgres18TestServer postgres;

    @Autowired private WebApplicationContext webApplicationContext;
    @Autowired private UserLifecycleService userLifecycleService;
    @Autowired private PasswordHashService passwordHashService;
    @Autowired private RateLimitStore rateLimitStore;
    @Autowired private VideoAssetRepository videoAssetRepository;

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
    static void configureDatasource(DynamicPropertyRegistry registry) {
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
    @Order(1)
    @DisplayName("QA-015: Complete 5-Persona Golden UAT Lifecycle with 25-Student Upper Egypt Pilot Cohort")
    void qa015_goldenMultiPersonaUatAnd25StudentPilotCohort() throws Exception {
        String run = String.format(Locale.ROOT, "%05d", Math.abs(UUID.randomUUID().hashCode() % 80000) + 10000);
        String pass = "PilotUat#2026!";
        String hash = passwordHashService.hash(pass);

        // 1. Provision Super Admin, Teacher, Moderator, and Support accounts
        userLifecycleService.createAccount("0108" + run + "01", "uat-admin-" + run + "@taleb.eg", hash, "مدير المنصة", UserRole.SUPER_ADMIN, true);
        String adminToken = login("0108" + run + "01", pass, null);

        UserAccountView teacher = userLifecycleService.createAccount("0108" + run + "02", "uat-teacher-" + run + "@taleb.eg", hash, "أ. محمود الصعيدي", UserRole.TEACHER, true);
        String teacherToken = login("0108" + run + "02", pass, null);

        UserAccountView moderator = userLifecycleService.createAccount("0108" + run + "03", "uat-mod-" + run + "@taleb.eg", hash, "معاون الفيزياء", UserRole.MODERATOR, true);
        String moderatorToken = login("0108" + run + "03", pass, null);

        userLifecycleService.createAccount("0108" + run + "04", "uat-support-" + run + "@taleb.eg", hash, "مسؤول باب العون", UserRole.SUPPORT, true);
        String supportToken = login("0108" + run + "04", pass, null);

        // 2. Super Admin (A-01..A-04): Onboards Teacher Space & inspects Health + Audit Log
        mockMvc.perform(post("/api/v1/admin/teachers")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                teacher.id(), "أ. محمود الصعيدي — فيزياء ٣ث", "saidi-phy-" + run, "فيزياء", "مساحة الفوج التجريبي", 300, 5))))
                .andExpect(status().isCreated());

        MvcResult healthRes = mockMvc.perform(get("/api/v1/admin/health/dashboard")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(healthRes.getResponse().getContentAsString())
                .doesNotContain("password")
                .doesNotContain("secret");

        mockMvc.perform(get("/api/v1/admin/audit-logs")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        // 3. Teacher binds Moderator with FULL bundle; Moderator authors Course, Section, Lesson + PDF, Questions & Exam
        mockMvc.perform(post("/api/v1/teacher/staff")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AddStaffRequest(moderator.id()))))
                .andExpect(status().isCreated());
        mockMvc.perform(put("/api/v1/teacher/staff/" + moderator.id() + "/permissions/bundle/FULL")
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isOk());

        MvcResult courseRes = mockMvc.perform(post("/api/v1/teacher/courses")
                        .header("Authorization", "Bearer " + moderatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateCourseRequest(
                                "مراجعة الكهربية للفوج التجريبي", "pilot-elec-" + run, "منهج 3 ثانوي كامل", CourseGradeLevel.SEC_3, null, 25000, "EGP"))))
                .andExpect(status().isCreated()).andReturn();
        UUID courseId = UUID.fromString(objectMapper.readTree(courseRes.getResponse().getContentAsString()).at("/data/id").asText());

        MvcResult secRes = mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/sections")
                        .header("Authorization", "Bearer " + moderatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateSectionRequest("الفصل الأول: التيار الكهربي وقانون أوم", 0))))
                .andExpect(status().isCreated()).andReturn();
        UUID sectionId = UUID.fromString(objectMapper.readTree(secRes.getResponse().getContentAsString()).at("/data/id").asText());

        VideoAsset readyVideo = VideoAsset.createPendingUpload(UUID.randomUUID(), teacher.id(), "mock", "uat-vid-" + run, "شرح قانون أوم", moderator.id());
        readyVideo.markReady(100);
        readyVideo = videoAssetRepository.saveAndFlush(readyVideo);

        MvcResult lessonRes = mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/sections/" + sectionId + "/lessons")
                        .header("Authorization", "Bearer " + moderatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateLessonRequest(
                                "المحاضرة الأولى: قانون أوم للدائرة المغلقة", "شرح وتطبيقات", 0, false, 5, readyVideo.getId()))))
                .andExpect(status().isCreated()).andReturn();
        UUID lessonId = UUID.fromString(objectMapper.readTree(lessonRes.getResponse().getContentAsString()).at("/data/id").asText());

        MvcResult attachRes = mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/lessons/" + lessonId + "/attachments")
                        .header("Authorization", "Bearer " + moderatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateLessonAttachmentRequest(
                                "teachers/" + teacher.id() + "/handouts/ohm-" + run + ".pdf", "ملزمة قانون أوم.pdf", "application/pdf", 262_144L))))
                .andExpect(status().isCreated()).andReturn();
        UUID attachmentId = UUID.fromString(objectMapper.readTree(attachRes.getResponse().getContentAsString()).at("/data/id").asText());

        // Moderator submits Lesson & Course for review, and BR-02 strictly blocks Moderator from approving/publishing!
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/lessons/" + lessonId + "/submit")
                        .header("Authorization", "Bearer " + moderatorToken))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/submit")
                        .header("Authorization", "Bearer " + moderatorToken))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/approve")
                        .header("Authorization", "Bearer " + moderatorToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/publish")
                        .header("Authorization", "Bearer " + moderatorToken))
                .andExpect(status().isForbidden());

        // Teacher approves & publishes Lesson and Course
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/lessons/" + lessonId + "/approve")
                        .header("Authorization", "Bearer " + teacherToken)).andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/lessons/" + lessonId + "/publish")
                        .header("Authorization", "Bearer " + teacherToken)).andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/approve")
                        .header("Authorization", "Bearer " + teacherToken)).andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/publish")
                        .header("Authorization", "Bearer " + teacherToken)).andExpect(status().isOk());

        // Moderator authors Question Bank & Exam; Moderator cannot publish Exam (403); Teacher publishes Exam
        UUID mcqId = createQuestion(moderatorToken, QuestionType.MCQ_SINGLE, "تُقاس المقاومة النوعية بوحدة:",
                List.of(new QuestionOptionRequest("أوم . متر", true, 0), new QuestionOptionRequest("أوم / متر", false, 1)));
        UUID essayId = createQuestion(moderatorToken, QuestionType.ESSAY, "استنتج العلاقة بين فرق الجهد والقوة الدافعة الكهربية.", List.of());

        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        CreateExamRequest examReq = new CreateExamRequest(
                courseId, null, "امتحان الشهر الأول — الفوج التجريبي", "أجب عن جميع الأسئلة",
                now.minus(10, ChronoUnit.MINUTES), now.plus(90, ChronoUnit.MINUTES),
                45, 1, ExamResultPolicy.MANUAL, false, BigDecimal.ZERO);
        MvcResult examRes = mockMvc.perform(post("/api/v1/teacher/assessments/exams")
                        .header("Authorization", "Bearer " + moderatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(examReq)))
                .andExpect(status().isCreated()).andReturn();
        UUID examId = UUID.fromString(objectMapper.readTree(examRes.getResponse().getContentAsString()).at("/data/id").asText());

        mockMvc.perform(post("/api/v1/teacher/assessments/" + examId + "/questions/batch")
                        .header("Authorization", "Bearer " + moderatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new BatchAddExamQuestionsRequest(List.of(
                                new AddExamQuestionRequest(mcqId, new BigDecimal("5.00"), 0),
                                new AddExamQuestionRequest(essayId, new BigDecimal("5.00"), 1))))))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/teacher/assessments/" + examId + "/publish")
                        .header("Authorization", "Bearer " + moderatorToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/teacher/assessments/" + examId + "/publish")
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isOk());

        // 4. Teacher generates a 30-code Pilot Activation Batch + Burn-After-Export printable PDF check (ENR-002, ENR-004)
        MvcResult codeBatchRes = mockMvc.perform(post("/api/v1/teacher/activation-batches")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateActivationCodeBatchRequest(
                                courseId, 30, null, "دفعة الفوج التجريبي الأول"))))
                .andExpect(status().isCreated()).andReturn();
        JsonNode batchJson = objectMapper.readTree(codeBatchRes.getResponse().getContentAsString()).at("/data");
        UUID batchId = UUID.fromString(batchJson.at("/id").asText());
        List<String> activationCodes = new ArrayList<>();
        batchJson.at("/codes").forEach(n -> activationCodes.add(n.asText()));
        assertThat(activationCodes).hasSize(30);

        MvcResult pdfExportRes = mockMvc.perform(post("/api/v1/teacher/activation-batches/" + batchId + "/export?format=PDF")
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isOk()).andReturn();
        assertThat(new String(pdfExportRes.getResponse().getContentAsByteArray(), 0, 4, StandardCharsets.US_ASCII)).isEqualTo("%PDF");

        // Second export on the same batch is burned (410 Gone ENR-001 — ENR-004)
        mockMvc.perform(post("/api/v1/teacher/activation-batches/" + batchId + "/export?format=PDF")
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("ENR-001"));

        // 5. 25-Student Pilot Cohort (S-01..S-11): Onboard, redeem codes, watch lesson, take exam, submit!
        List<UUID> studentIds = new ArrayList<>();
        List<String> studentPhones = new ArrayList<>();
        List<String> studentTokens = new ArrayList<>();
        List<UUID> attemptIds = new ArrayList<>();
        List<Long> essayExamQuestionIds = new ArrayList<>();

        for (int i = 0; i < PILOT_COHORT_SIZE; i++) {
            rateLimitStore.resetLocalCounters();
            String phone = String.format(Locale.ROOT, "011%s%03d", run, i + 10);
            String gov = UPPER_EGYPT_GOVERNORATES[i % UPPER_EGYPT_GOVERNORATES.length];
            UserAccountView st = userLifecycleService.createStudentAccount(
                    phone, "pilot-st-" + run + "-" + i + "@taleb.eg", hash,
                    "طالب صعيدي " + (i + 1), GradeLevel.SEC_3, gov, null, true);
            String fp = "pilot-mobile-fp-" + i;
            String stToken = login(phone, pass, fp);

            studentIds.add(st.id());
            studentPhones.add(phone);
            studentTokens.add(stToken);

            // Redeem unique single-use activation code
            mockMvc.perform(post("/api/v1/student/activation-codes/redeem")
                            .header("Authorization", "Bearer " + stToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new RedeemActivationCodeRequest(activationCodes.get(i)))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.courseId").value(courseId.toString()));

            // Representative full media + PDF flow on Pilot Student #0 (and watch completion across cohort)
            if (i == 0) {
                mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/lessons/" + lessonId + "/playback")
                                .header("Authorization", "Bearer " + stToken)
                                .header("X-Device-Fingerprint", fp))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.data.hlsUrl").isNotEmpty())
                        .andExpect(jsonPath("$.data.watermark").isNotEmpty());

                mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/lessons/" + lessonId + "/attachments/" + attachmentId + "/ticket")
                                .header("Authorization", "Bearer " + stToken))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.data.downloadUrl").isNotEmpty());
            }

            // Watch progress >= 60% completion via two realistic 35s heartbeats (deltaSec <= 60s anti-cheat cap)
            mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/lessons/" + lessonId + "/heartbeat")
                            .header("Authorization", "Bearer " + stToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"positionSec\":35,\"deltaSec\":35,\"startSession\":true}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.completed").value(false));
            mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/lessons/" + lessonId + "/heartbeat")
                            .header("Authorization", "Bearer " + stToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"positionSec\":70,\"deltaSec\":35,\"startSession\":false}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.completed").value(true));

            // Start timed exam, autosave MCQ + Essay, and submit
            MvcResult startRes = mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/start")
                            .header("Authorization", "Bearer " + stToken)
                            .header("Idempotency-Key", "uat-start-" + i))
                    .andExpect(status().isCreated()).andReturn();
            String startBody = startRes.getResponse().getContentAsString();
            assertThat(startBody).doesNotContain("\"isCorrect\"");

            JsonNode attemptData = objectMapper.readTree(startBody).at("/data");
            UUID attemptId = UUID.fromString(attemptData.at("/attemptId").asText());
            Long eqMcqId = attemptData.at("/questions/0/id").asLong();
            Long correctOptId = attemptData.at("/questions/0/options/0/id").asLong();
            Long eqEssayId = attemptData.at("/questions/1/id").asLong();

            attemptIds.add(attemptId);
            essayExamQuestionIds.add(eqEssayId);

            mockMvc.perform(put("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/" + attemptId + "/answers")
                            .header("Authorization", "Bearer " + stToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new AutosaveAnswersRequest(List.of(
                                    new AutosaveAnswerItem(eqMcqId, List.of(correctOptId), null, null, 1L),
                                    new AutosaveAnswerItem(eqEssayId, List.of(), "V = VB - I * r طبقاً لقانون بقاء الطاقة", null, 1L))))))
                    .andExpect(status().isOk());

            mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/" + attemptId + "/submit")
                            .header("Authorization", "Bearer " + stToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.status").value("PENDING_MANUAL"));
        }

        // 6. Moderator grades first 10 essays, Teacher grades remaining 15 essays -> 25/25 GRADED (9.50 / 10.00)
        for (int i = 0; i < PILOT_COHORT_SIZE; i++) {
            String graderToken = (i < 10) ? moderatorToken : teacherToken;
            mockMvc.perform(put("/api/v1/teacher/grading/attempts/" + attemptIds.get(i) + "/questions/" + essayExamQuestionIds.get(i))
                            .header("Authorization", "Bearer " + graderToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new GradeEssayAnswerRequest(
                                    new BigDecimal("4.50"), "إجابة علمية منضبطة يا بطل", null))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.attemptStatus").value("GRADED"))
                    .andExpect(jsonPath("$.data.finalScore").value(9.5));
        }

        // Before teacher releases MANUAL results: score is strictly withheld (BR-14)
        mockMvc.perform(get("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/" + attemptIds.get(0) + "/result")
                        .header("Authorization", "Bearer " + studentTokens.get(0)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resultsAvailable").value(false));

        // Teacher releases results & inspects Teacher Dashboard + Exam Analytics Summary (25 attempts)
        mockMvc.perform(post("/api/v1/teacher/assessments/" + examId + "/release-results")
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/teacher/dashboard")
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/teacher/grading/reports/exams/" + examId + "/summary")
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.completedAttempts").value(PILOT_COHORT_SIZE))
                .andExpect(jsonPath("$.data.pendingManualAttempts").value(0));

        // Student #0 now sees full released result (9.5), Student Dashboard, and In-App Notifications
        mockMvc.perform(get("/api/v1/student/courses/" + courseId + "/assessments/" + examId + "/attempts/" + attemptIds.get(0) + "/result")
                        .header("Authorization", "Bearer " + studentTokens.get(0)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resultsAvailable").value(true))
                .andExpect(jsonPath("$.data.finalScore").value(9.5));

        mockMvc.perform(get("/api/v1/student/dashboard")
                        .header("Authorization", "Bearer " + studentTokens.get(0)))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/notifications")
                        .header("Authorization", "Bearer " + studentTokens.get(0)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isNotEmpty());

        // 7. Support Triage Journey (A-05): Student #0 changes phone -> blocked by SEC-008 -> Support resets device -> Login succeeds
        rateLimitStore.resetLocalCounters();
        mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Device-Fingerprint", "replacement-android-phone-fp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(studentPhones.get(0), pass))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SEC-008"));

        MvcResult supportSearchRes = mockMvc.perform(get("/api/v1/support/students/search")
                        .header("Authorization", "Bearer " + supportToken)
                        .param("query", "طالب صعيدي 1")
                        .param("reason", "فحص حساب الطالب لإعادة ربط الهاتف الجديد"))
                .andExpect(status().isOk()).andReturn();
        String supportSearchJson = supportSearchRes.getResponse().getContentAsString();
        assertThat(supportSearchJson)
                .contains("****")
                .doesNotContain(studentPhones.get(0));

        // Support is strictly forbidden from authoring teacher courses (403)
        mockMvc.perform(post("/api/v1/teacher/courses")
                        .header("Authorization", "Bearer " + supportToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateCourseRequest(
                                "غير مصرح", "unauth-" + run, "وصف", CourseGradeLevel.SEC_3, null, 1000, "EGP"))))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/support/students/" + studentIds.get(0) + "/devices/reset")
                        .header("Authorization", "Bearer " + supportToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SupportActionReasonRequest(
                                "تغيير هاتف الطالب الرسمي بطلب موثق في باب العون"))))
                .andExpect(status().isOk());

        String reloginToken = login(studentPhones.get(0), pass, "replacement-android-phone-fp");
        assertThat(reloginToken).isNotBlank();
    }

    @Test
    @Order(2)
    @DisplayName("REL-001: Automated Go-Live Readiness & Security Checklist Audit (final.pdf §11.8 & Appendix B)")
    void rel001_goLiveRepositoryAndSecurityReadinessAudit() throws Exception {
        Path root = Path.of("").toAbsolutePath();

        // 1. Non-root Backend & Frontend Dockerfiles
        String backendDockerfile = Files.readString(root.resolve("Dockerfile"));
        assertThat(backendDockerfile)
                .contains("USER 10001:10001")
                .contains("MaxRAMPercentage=70.0")
                .contains("ExitOnOutOfMemoryError");

        String frontendDockerfile = Files.readString(root.resolve("frontend/Dockerfile"));
        assertThat(frontendDockerfile).contains("nginx-unprivileged");

        // 2. Production Compose network isolation (internal_net: true, no public DB/Redis host ports)
        String prodCompose = Files.readString(root.resolve("ops/docker-compose.prod.yml"));
        assertThat(prodCompose)
                .contains("internal: true")
                .doesNotContain(":5432\"")
                .doesNotContain(":6379\"");

        // 3. Hardened Nginx TLS 1.2/1.3, HSTS, CSP, rate limiting, and 404 block on /actuator/ & /swagger-ui
        String nginxConf = Files.readString(root.resolve("ops/nginx/nginx.conf"));
        assertThat(nginxConf)
                .contains("TLSv1.2 TLSv1.3")
                .contains("Strict-Transport-Security")
                .contains("Content-Security-Policy")
                .contains("limit_req_zone")
                .contains("/actuator/")
                .contains("return 404;");

        // 4. Encrypted Backup, Restore Drill, Rolling Deploy Freeze Guard, Secret Scanner, Runbooks & Legal Policy
        assertThat(root.resolve("ops/scripts/backup.sh")).exists();
        assertThat(root.resolve("ops/scripts/restore-test.sh")).exists();
        assertThat(Files.readString(root.resolve("ops/scripts/deploy.sh"))).contains("EXAM_CODE_FREEZE");
        assertThat(root.resolve(".gitleaks.toml")).exists();
        assertThat(root.resolve("docs/ops/INCIDENT_RUNBOOKS.md")).exists();
        assertThat(root.resolve("docs/ops/EXAM_DAY_PLAYBOOK.md")).exists();
        assertThat(Files.readString(root.resolve("docs/release/PRIVACY_AND_TERMS_AR.md")))
                .contains("151 لسنة 2020")
                .contains("D-012");
        assertThat(root.resolve("docs/release/UAT_EXECUTION_WORKBOOK_AND_SIGNOFF.md")).exists();
        assertThat(root.resolve("docs/release/GO_LIVE_READINESS_CHECKLIST_AND_GONOGO.md")).exists();
        assertThat(root.resolve("docs/release/PILOT_LAUNCH_AND_COHORT_EXPANSION_PLAN.md")).exists();
    }

    @Test
    @Order(3)
    @DisplayName("REL-002 & REL-003: Controlled Pilot Pre-Flight & 72-Hour Cohort Expansion Gate Policy")
    void rel002_rel003_pilotPreFlightAndCohortExpansionGatePolicy() {
        CohortExpansionGateEvaluator evaluator = new CohortExpansionGateEvaluator();

        // REL-002: Block Pilot launch during exam week or outside [50..300] or with open Sev-1
        GateDecision blockedPilot = evaluator.evaluatePilotLaunch(
                new PilotPreFlightInput(450, false, true, 1, false));
        assertThat(blockedPilot.approved()).isFalse();
        assertThat(blockedPilot.blockingReasons()).hasSize(5);

        GateDecision approvedPilot = evaluator.evaluatePilotLaunch(
                new PilotPreFlightInput(150, true, false, 0, true));
        assertThat(approvedPilot.approved()).isTrue();
        assertThat(approvedPilot.targetStage()).isEqualTo("COHORT_0_PILOT");
        assertThat(approvedPilot.recommendedMaxStudents()).isEqualTo(300);

        // REL-003 Negative checks: <72h window, >=0.5% 5xx, >=500ms p95, open Sev-1, unresolved complaints, exam freeze
        GateDecision failedWindow = evaluator.evaluateExpansionGate(
                new CohortTelemetrySnapshot(250, 48, 0.12, 190, 0, 0, false));
        assertThat(failedWindow.approved()).isFalse();
        assertThat(failedWindow.blockingReasons()).anyMatch(r -> r.startsWith("INSUFFICIENT_OBSERVATION_WINDOW"));

        GateDecision failedTelemetry = evaluator.evaluateExpansionGate(
                new CohortTelemetrySnapshot(250, 72, 0.50, 500, 1, 2, true));
        assertThat(failedTelemetry.approved()).isFalse();
        assertThat(failedTelemetry.blockingReasons()).hasSize(5);

        // REL-003 Positive progression across waves: 250 -> 1,000 -> 3,000 -> 10,000 -> 30,000
        GateDecision wave1 = evaluator.evaluateExpansionGate(
                new CohortTelemetrySnapshot(250, 72, 0.08, 185, 0, 0, false));
        assertThat(wave1.approved()).isTrue();
        assertThat(wave1.targetStage()).isEqualTo("COHORT_1_1000");
        assertThat(wave1.recommendedMaxStudents()).isEqualTo(1_000);

        GateDecision wave2 = evaluator.evaluateExpansionGate(
                new CohortTelemetrySnapshot(950, 72, 0.15, 240, 0, 0, false));
        assertThat(wave2.approved()).isTrue();
        assertThat(wave2.targetStage()).isEqualTo("COHORT_2_3000");
        assertThat(wave2.recommendedMaxStudents()).isEqualTo(3_000);

        GateDecision wave3 = evaluator.evaluateExpansionGate(
                new CohortTelemetrySnapshot(2_800, 96, 0.11, 310, 0, 0, false));
        assertThat(wave3.approved()).isTrue();
        assertThat(wave3.targetStage()).isEqualTo("COHORT_3_10000");
        assertThat(wave3.recommendedMaxStudents()).isEqualTo(10_000);

        GateDecision wave4 = evaluator.evaluateExpansionGate(
                new CohortTelemetrySnapshot(8_500, 72, 0.09, 295, 0, 0, false));
        assertThat(wave4.approved()).isTrue();
        assertThat(wave4.targetStage()).isEqualTo("COHORT_4_MULTI_TEACHER_30000");
        assertThat(wave4.recommendedMaxStudents()).isEqualTo(30_000);
    }

    private UUID createQuestion(String token, QuestionType type, String prompt, List<QuestionOptionRequest> options) throws Exception {
        CreateQuestionRequest req = new CreateQuestionRequest(
                type, prompt, null, new BigDecimal("5.00"), "الشرح النموذجي التفصيلي",
                ExplanationPolicy.AFTER_SUBMISSION, "كهربية", "فيزياء", QuestionDifficulty.MEDIUM, List.of("pilot"), options);
        MvcResult res = mockMvc.perform(post("/api/v1/teacher/questions")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated()).andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/id").asText());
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
