package com.elsaidi.TalebSaidi.assessment.api;

import com.elsaidi.TalebSaidi.assessment.domain.ExamKind;
import com.elsaidi.TalebSaidi.assessment.domain.ExamResultPolicy;
import com.elsaidi.TalebSaidi.assessment.domain.ExamStatus;
import com.elsaidi.TalebSaidi.assessment.domain.ExamWindowState;
import com.elsaidi.TalebSaidi.assessment.domain.ExplanationPolicy;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionDifficulty;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionType;
import com.elsaidi.TalebSaidi.catalog.api.CreateCourseRequest;
import com.elsaidi.TalebSaidi.catalog.api.CreateLessonRequest;
import com.elsaidi.TalebSaidi.catalog.api.CreateSectionRequest;
import com.elsaidi.TalebSaidi.catalog.domain.CourseGradeLevel;
import com.elsaidi.TalebSaidi.enrollment.domain.EnrollmentSource;
import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.common.security.StaffPermission;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.enrollment.domain.Enrollment;
import com.elsaidi.TalebSaidi.enrollment.infrastructure.EnrollmentRepository;
import com.elsaidi.TalebSaidi.identity.api.UserAccountView;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.GradeLevel;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.media.domain.VideoAsset;
import com.elsaidi.TalebSaidi.media.infrastructure.persistence.VideoAssetRepository;
import com.elsaidi.TalebSaidi.teacherspace.api.AddStaffRequest;
import com.elsaidi.TalebSaidi.teacherspace.api.CreateTeacherSpaceRequest;
import com.elsaidi.TalebSaidi.teacherspace.api.ModifyStaffPermissionsRequest;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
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
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@DisplayName("ASM-005, ASM-006, ASM-007: Question Assembly, Snapshot Freeze, & Review State Machine Integration Tests")
class ExamAssemblyAndFreezeIntegrationTest {

    private static Postgres18TestServer postgres;

    @Autowired private WebApplicationContext webApplicationContext;
    @Autowired private UserLifecycleService userLifecycleService;
    @Autowired private PasswordHashService passwordHashService;
    @Autowired private RateLimitStore rateLimitStore;
    @Autowired private EnrollmentRepository enrollmentRepository;
    @Autowired private VideoAssetRepository videoAssetRepository;
    @Autowired private JdbcTemplate jdbcTemplate;

    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

    private static boolean fixtureReady = false;
    private static UUID teacherId;
    private static String teacherToken;
    private static String assistantToken;
    private static String enrolledStudentToken;
    private static String unenrolledStudentToken;

    private static UUID courseId;
    private static UUID lessonId;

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

    @BeforeEach
    void setupFixture() throws Exception {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();

        if (!fixtureReady) {
            rateLimitStore.resetLocalCounters();
            String runId = String.format(java.util.Locale.ROOT, "%06d", Math.abs(UUID.randomUUID().hashCode() % 900000) + 100000);
            String pass = "Password123!";
            String hash = passwordHashService.hash(pass);

            userLifecycleService.createAccount("010" + runId.substring(0, 6) + "01", "asm-as-admin" + runId + "@test.com", hash, "Super Admin", UserRole.SUPER_ADMIN, true);
            String adminToken = loginAndGetToken("010" + runId.substring(0, 6) + "01", pass);

            UserAccountView ta = userLifecycleService.createAccount("010" + runId.substring(0, 6) + "02", "asm-as-t" + runId + "@test.com", hash, "أستاذ الرياضيات", UserRole.TEACHER, true);
            teacherId = ta.id();
            teacherToken = loginAndGetToken("010" + runId.substring(0, 6) + "02", pass);

            UserAccountView assistant = userLifecycleService.createAccount("010" + runId.substring(0, 6) + "03", "asm-as-mod" + runId + "@test.com", hash, "مساعد الأستاذ", UserRole.MODERATOR, true);

            UserAccountView sEnrolled = userLifecycleService.createStudentAccount("010" + runId.substring(0, 6) + "04", "asm-as-s1" + runId + "@test.com", hash, "طالب 1", GradeLevel.SEC_3, "أسيوط", "01044448881", true);
            enrolledStudentToken = loginAndGetToken("010" + runId.substring(0, 6) + "04", pass);

            userLifecycleService.createStudentAccount("010" + runId.substring(0, 6) + "05", "asm-as-s2" + runId + "@test.com", hash, "طالب 2", GradeLevel.SEC_3, "قنا", "01044448882", true);
            unenrolledStudentToken = loginAndGetToken("010" + runId.substring(0, 6) + "05", pass);

            mockMvc.perform(post("/api/v1/admin/teachers")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                    teacherId, "مستر الرياضيات", "math-space-" + runId, "رياضيات", "نبذة", 5000, 10))))
                    .andExpect(status().isCreated());

            mockMvc.perform(post("/api/v1/teacher/staff")
                            .header("Authorization", "Bearer " + teacherToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new AddStaffRequest(assistant.id()))))
                    .andExpect(status().isCreated());
            mockMvc.perform(post("/api/v1/teacher/staff/" + assistant.id() + "/permissions/grant")
                            .header("Authorization", "Bearer " + teacherToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new ModifyStaffPermissionsRequest(Set.of(StaffPermission.EXAM_DRAFT, StaffPermission.QUESTION_WRITE)))))
                    .andExpect(status().isOk());
            assistantToken = loginAndGetToken("010" + runId.substring(0, 6) + "03", pass);

            MvcResult cRes = mockMvc.perform(post("/api/v1/teacher/courses")
                            .header("Authorization", "Bearer " + teacherToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateCourseRequest(
                                    "جبر وهندسة 3ث", "algebra-geom-" + runId, "وصف الكورس", CourseGradeLevel.SEC_3, "covers/alg.jpg", 15000, "EGP"))))
                    .andExpect(status().isCreated())
                    .andReturn();
            courseId = UUID.fromString(objectMapper.readTree(cRes.getResponse().getContentAsString()).at("/data/id").asText());

            MvcResult sRes = mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/sections")
                            .header("Authorization", "Bearer " + teacherToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateSectionRequest("الفصل الأول", 0))))
                    .andExpect(status().isCreated())
                    .andReturn();
            UUID secId = UUID.fromString(objectMapper.readTree(sRes.getResponse().getContentAsString()).at("/data/id").asText());

            VideoAsset va = VideoAsset.createPendingUpload(UUID.randomUUID(), teacherId, "mock", "mock-va-" + runId, "درس 1", teacherId);
            va.markReady(1200);
            va = videoAssetRepository.saveAndFlush(va);

            MvcResult lRes = mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/sections/" + secId + "/lessons")
                            .header("Authorization", "Bearer " + teacherToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateLessonRequest("مقدمة الجبر", "شرح", 0, false, 5, va.getId()))))
                    .andExpect(status().isCreated())
                    .andReturn();
            lessonId = UUID.fromString(objectMapper.readTree(lRes.getResponse().getContentAsString()).at("/data/id").asText());

            mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/lessons/" + lessonId + "/submit").header("Authorization", "Bearer " + teacherToken)).andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/lessons/" + lessonId + "/approve").header("Authorization", "Bearer " + teacherToken)).andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/lessons/" + lessonId + "/publish").header("Authorization", "Bearer " + teacherToken)).andExpect(status().isOk());

            mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/submit").header("Authorization", "Bearer " + teacherToken)).andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/approve").header("Authorization", "Bearer " + teacherToken)).andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/publish").header("Authorization", "Bearer " + teacherToken)).andExpect(status().isOk());

            // Active enrollment for sEnrolled
            Enrollment enr = Enrollment.createOpenEnded(sEnrolled.id(), courseId, EnrollmentSource.CODE);
            enrollmentRepository.saveAndFlush(enr);

            fixtureReady = true;
        }
    }

    private String loginAndGetToken(String phone, String password) throws Exception {
        var res = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"" + phone + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString())
                .at("/data/accessToken/accessToken").asText();
    }

    // ==================== ASM-005: Question Assembly & Reorder & Total Marks Tests ====================

    @Test
    @Order(1)
    @DisplayName("ASM-005: Question Assembly (Add, Batch Add, Update Marks, Reorder, Delete, and Total Marks Auto-Recalculation)")
    void test01_questionAssemblyAddBatchUpdateReorderDelete() throws Exception {
        // 1. Create two questions in the Question Bank (ASM-002)
        MvcResult q1Res = mockMvc.perform(post("/api/v1/teacher/questions")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateQuestionRequest(
                                QuestionType.MCQ_SINGLE,
                                "ما هو جذر 16؟",
                                null,
                                new BigDecimal("4.00"),
                                "الجذر التربيعي للعدد 16 هو 4",
                                ExplanationPolicy.AFTER_RESULTS_RELEASE,
                                "الجبر",
                                "الرياضيات",
                                QuestionDifficulty.EASY,
                                List.of("جبر", "جذور"),
                                List.of(
                                        new QuestionOptionRequest("4", true, 0),
                                        new QuestionOptionRequest("8", false, 1)
                                )
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID q1Id = UUID.fromString(objectMapper.readTree(q1Res.getResponse().getContentAsString()).at("/data/id").asText());

        MvcResult q2Res = mockMvc.perform(post("/api/v1/teacher/questions")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateQuestionRequest(
                                QuestionType.TRUE_FALSE,
                                "الصفر عدد نسبي",
                                null,
                                new BigDecimal("2.00"),
                                "نعم الصفر عدد نسبي",
                                ExplanationPolicy.AFTER_RESULTS_RELEASE,
                                "الأعداد",
                                "الرياضيات",
                                QuestionDifficulty.EASY,
                                List.of("أعداد"),
                                List.of(
                                        new QuestionOptionRequest("صح", true, 0),
                                        new QuestionOptionRequest("خطأ", false, 1)
                                )
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID q2Id = UUID.fromString(objectMapper.readTree(q2Res.getResponse().getContentAsString()).at("/data/id").asText());

        // 2. Create Draft Homework
        MvcResult hwRes = mockMvc.perform(post("/api/v1/teacher/assessments/homeworks")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateHomeworkRequest(
                                courseId, lessonId, "واجب 1 تجريبي", null, null, null, null, 3, ExamResultPolicy.IMMEDIATE, false, BigDecimal.ZERO
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID examId = UUID.fromString(objectMapper.readTree(hwRes.getResponse().getContentAsString()).at("/data/id").asText());

        // 3. Add Q1 to Exam with overrideMarks=5.00
        MvcResult addRes = mockMvc.perform(post("/api/v1/teacher/assessments/" + examId + "/questions")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AddExamQuestionRequest(q1Id, new BigDecimal("5.00"), 0))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.marks").value(5.0))
                .andExpect(jsonPath("$.data.options", hasSize(2)))
                .andExpect(jsonPath("$.data.options[0].correct").value(true))
                .andReturn();
        Long eq1Id = objectMapper.readTree(addRes.getResponse().getContentAsString()).at("/data/id").asLong();

        // Verify exam totalMarks is now 5.00
        mockMvc.perform(get("/api/v1/teacher/assessments/" + examId)
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalMarks").value(5.0));

        // 4. Batch add Q2 with overrideMarks=3.00
        mockMvc.perform(post("/api/v1/teacher/assessments/" + examId + "/questions/batch")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new BatchAddExamQuestionsRequest(
                                List.of(new AddExamQuestionRequest(q2Id, new BigDecimal("3.00"), 1))
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data", hasSize(1)));

        // Verify exam totalMarks is now 5 + 3 = 8.00
        mockMvc.perform(get("/api/v1/teacher/assessments/" + examId)
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalMarks").value(8.0));

        // 5. List questions for teacher
        MvcResult listRes = mockMvc.perform(get("/api/v1/teacher/assessments/" + examId + "/questions")
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(2)))
                .andReturn();
        Long eq2Id = objectMapper.readTree(listRes.getResponse().getContentAsString()).at("/data/1/id").asLong();

        // 6. Update marks on EQ1 from 5.00 to 10.00
        mockMvc.perform(put("/api/v1/teacher/assessments/" + examId + "/questions/" + eq1Id)
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateExamQuestionRequest(new BigDecimal("10.00"), null))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.marks").value(10.0));

        // Verify totalMarks is now 10 + 3 = 13.00
        mockMvc.perform(get("/api/v1/teacher/assessments/" + examId)
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalMarks").value(13.0));

        // 7. Reorder questions (put eq2 first, eq1 second)
        mockMvc.perform(put("/api/v1/teacher/assessments/" + examId + "/questions/reorder")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ReorderExamQuestionsRequest(List.of(eq2Id, eq1Id)))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(eq2Id))
                .andExpect(jsonPath("$.data[0].sortOrder").value(0))
                .andExpect(jsonPath("$.data[1].id").value(eq1Id))
                .andExpect(jsonPath("$.data[1].sortOrder").value(1));

        // 8. Delete EQ2
        mockMvc.perform(delete("/api/v1/teacher/assessments/" + examId + "/questions/" + eq2Id)
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isOk());

        // Verify totalMarks drops back to 10.00
        mockMvc.perform(get("/api/v1/teacher/assessments/" + examId)
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalMarks").value(10.0));
    }

    // ==================== ASM-006 & BR-07: Snapshot Freeze & Trigger Immobility Tests ====================

    @Test
    @Order(2)
    @DisplayName("ASM-006 & BR-07: Modifying or archiving question in bank after publish does NOT alter published exam snapshot, and DB triggers forbid modifications")
    void test02_snapshotImmutabilityAndFrozenTriggersOnPublish() throws Exception {
        // 1. Create a question in the bank
        MvcResult qRes = mockMvc.perform(post("/api/v1/teacher/questions")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateQuestionRequest(
                                QuestionType.MCQ_SINGLE,
                                "ما هو عاصمة فرنسا؟",
                                null,
                                new BigDecimal("5.00"),
                                "باريس هي العاصمة",
                                ExplanationPolicy.AFTER_RESULTS_RELEASE,
                                "جغرافيا",
                                "عام",
                                QuestionDifficulty.EASY,
                                List.of("عواصم"),
                                List.of(
                                        new QuestionOptionRequest("باريس", true, 0),
                                        new QuestionOptionRequest("ليون", false, 1)
                                )
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID qId = UUID.fromString(objectMapper.readTree(qRes.getResponse().getContentAsString()).at("/data/id").asText());

        // 2. Create and assemble into a Homework
        MvcResult hwRes = mockMvc.perform(post("/api/v1/teacher/assessments/homeworks")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateHomeworkRequest(
                                courseId, lessonId, "واجب العواصم المجمّد", null, null, null, null, 1, ExamResultPolicy.IMMEDIATE, false, BigDecimal.ZERO
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID examId = UUID.fromString(objectMapper.readTree(hwRes.getResponse().getContentAsString()).at("/data/id").asText());

        MvcResult addRes = mockMvc.perform(post("/api/v1/teacher/assessments/" + examId + "/questions")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AddExamQuestionRequest(qId, null, 0))))
                .andExpect(status().isCreated())
                .andReturn();
        Long eqId = objectMapper.readTree(addRes.getResponse().getContentAsString()).at("/data/id").asLong();

        // 3. Publish the Homework (Teacher owner)
        mockMvc.perform(post("/api/v1/teacher/assessments/" + examId + "/publish")
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PUBLISHED"));

        // 4. NOW: Mutate the source question in the question bank (change text, options, marks)
        mockMvc.perform(put("/api/v1/teacher/questions/" + qId)
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateQuestionRequest(
                                QuestionType.MCQ_SINGLE,
                                "ما هو عاصمة ألمانيا؟ (تم التعديل)",
                                null,
                                new BigDecimal("20.00"),
                                "برلين هي العاصمة",
                                ExplanationPolicy.NEVER,
                                "أوروبا",
                                "تاريخ",
                                QuestionDifficulty.HARD,
                                List.of("تعديل"),
                                List.of(
                                        new QuestionOptionRequest("برلين", true, 0),
                                        new QuestionOptionRequest("ميونخ", false, 1)
                                ),
                                null
                        ))))
                .andExpect(status().isOk());

        // 5. Archive the source question in the bank
        mockMvc.perform(patch("/api/v1/teacher/questions/" + qId + "/archive")
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isOk());

        // 6. Assert published exam snapshot questions are 100% UNCHANGED (BR-07)
        MvcResult publishedSnapshotRes = mockMvc.perform(get("/api/v1/teacher/assessments/" + examId + "/questions")
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].text").value("ما هو عاصمة فرنسا؟")) // NOT Germany!
                .andExpect(jsonPath("$.data[0].marks").value(5.0)) // NOT 20.00!
                .andExpect(jsonPath("$.data[0].options[0].text").value("باريس"))
                .andReturn();

        // 7. Java Layer: Attempting to add questions to published exam fails with 400 ASSESSMENT_STATE_INVALID
        mockMvc.perform(post("/api/v1/teacher/assessments/" + examId + "/questions")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AddExamQuestionRequest(qId, null, 1))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ASM-005"));

        // 8. Database Layer: Direct SQL INSERT into exam_questions triggers PostgreSQL trigger trg_exam_questions_frozen
        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO exam_questions (exam_id, type, text, marks, sort_order) VALUES (?, 'ESSAY', 'Hacked question', 10.00, 99)",
                examId))
                .hasMessageContaining("is frozen");

        // 9. Database Layer: Direct SQL UPDATE to revert published exam status triggers trg_exam_unfreeze_forbidden
        assertThatThrownBy(() -> jdbcTemplate.update(
                "UPDATE exams SET status = 'DRAFT' WHERE id = ?", examId))
                .hasMessageContaining("cannot be reverted to status DRAFT");
    }

    // ==================== ASM-007 & BR-02: Review State Machine & PR Workflow Tests ====================

    @Test
    @Order(3)
    @DisplayName("ASM-007 & BR-02: Assistant submits for review, assistant CANNOT publish, teacher rejects with note, assistant resubmits, and teacher approves & publishes")
    void test03_reviewStateMachinePrWorkflowAndRoleSeparation() throws Exception {
        // 1. Create Question in bank
        MvcResult qRes = mockMvc.perform(post("/api/v1/teacher/questions")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateQuestionRequest(
                                QuestionType.ESSAY,
                                "اشرح نظرية فيثاغورس بالتفصيل",
                                null,
                                new BigDecimal("10.00"),
                                "مربع الوتر يساوي مجموع مربعي الضلعين",
                                ExplanationPolicy.AFTER_SUBMISSION,
                                "هندسة",
                                "رياضيات",
                                QuestionDifficulty.MEDIUM,
                                List.of("فيثاغورس"),
                                List.of()
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID qId = UUID.fromString(objectMapper.readTree(qRes.getResponse().getContentAsString()).at("/data/id").asText());

        // 2. Assistant creates draft exam with timing window
        Instant now = Instant.now();
        Instant startsAt = now.plus(1, ChronoUnit.HOURS);
        Instant endsAt = now.plus(3, ChronoUnit.HOURS);

        MvcResult examRes = mockMvc.perform(post("/api/v1/teacher/assessments/exams")
                        .header("Authorization", "Bearer " + assistantToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateExamRequest(
                                courseId, null, "امتحان نصف الفصل - هندسة", null, startsAt, endsAt, 60, 1, ExamResultPolicy.AFTER_CLOSE, true, BigDecimal.ZERO
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID examId = UUID.fromString(objectMapper.readTree(examRes.getResponse().getContentAsString()).at("/data/id").asText());

        // Assistant adds question
        mockMvc.perform(post("/api/v1/teacher/assessments/" + examId + "/questions")
                        .header("Authorization", "Bearer " + assistantToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AddExamQuestionRequest(qId, null, 0))))
                .andExpect(status().isCreated());

        // 3. Assistant submits for review
        mockMvc.perform(post("/api/v1/teacher/assessments/" + examId + "/submit-review")
                        .header("Authorization", "Bearer " + assistantToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SubmitExamReviewRequest("جاهز للمراجعة يا مستر"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING_REVIEW"))
                .andExpect(jsonPath("$.data.reviewNote").value("جاهز للمراجعة يا مستر"));

        // 4. Assistant attempts to publish directly -> DENIED with 403 at Spring Security RBAC (SEC-002 / BR-02)
        mockMvc.perform(post("/api/v1/teacher/assessments/" + examId + "/publish")
                        .header("Authorization", "Bearer " + assistantToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(org.hamcrest.Matchers.anyOf(
                        org.hamcrest.Matchers.is("SEC-002"),
                        org.hamcrest.Matchers.is("BIZ-005"))));

        // 5. Owning teacher rejects review with note
        mockMvc.perform(post("/api/v1/teacher/assessments/" + examId + "/reject")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RejectExamReviewRequest("يرجى تعديل صياغة السؤال وإضافة رسم توضيحي"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("REJECTED"))
                .andExpect(jsonPath("$.data.reviewNote").value("يرجى تعديل صياغة السؤال وإضافة رسم توضيحي"));

        // 6. Assistant re-submits after fix
        mockMvc.perform(post("/api/v1/teacher/assessments/" + examId + "/submit-review")
                        .header("Authorization", "Bearer " + assistantToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SubmitExamReviewRequest("تمت إضافة الرسم التوضيحي"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING_REVIEW"));

        // 7. Owning teacher approves and publishes
        mockMvc.perform(post("/api/v1/teacher/assessments/" + examId + "/publish")
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PUBLISHED"))
                .andExpect(jsonPath("$.data.approvedBy").value(teacherId.toString()));

        // 8. Verify content_reviews table has recorded the PR-review audit entries
        Integer reviewCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM content_reviews WHERE entity_type = 'EXAM' AND entity_id = ?",
                Integer.class,
                examId
        );
        assertThat(reviewCount).isGreaterThanOrEqualTo(4); // SUBMIT, REJECT, SUBMIT, PUBLISH
    }

    // ==================== ASM-007: Schedule Window Boundary & Student Entry Tests ====================

    @Test
    @Order(4)
    @DisplayName("ASM-007: Student entry enforcement strictly rejects UPCOMING and CLOSED exam windows using server time")
    void test04_scheduleWindowBoundaryAndStudentEntryEnforcement() throws Exception {
        Instant now = Instant.now();

        // 1. Create a question in bank
        MvcResult qRes = mockMvc.perform(post("/api/v1/teacher/questions")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateQuestionRequest(
                                QuestionType.TRUE_FALSE,
                                "مجموع زوايا المثلث 180 درجة",
                                null,
                                new BigDecimal("5.00"),
                                null,
                                ExplanationPolicy.NEVER,
                                "هندسة",
                                "رياضيات",
                                QuestionDifficulty.EASY,
                                List.of("مثلث"),
                                List.of(
                                        new QuestionOptionRequest("صح", true, 0),
                                        new QuestionOptionRequest("خطأ", false, 1)
                                )
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID qId = UUID.fromString(objectMapper.readTree(qRes.getResponse().getContentAsString()).at("/data/id").asText());

        // 2. Exam A: UPCOMING (starts in 2 hours, ends in 4 hours)
        Instant futureStart = now.plus(2, ChronoUnit.HOURS);
        Instant futureEnd = now.plus(4, ChronoUnit.HOURS);
        MvcResult upcomingExamRes = mockMvc.perform(post("/api/v1/teacher/assessments/exams")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateExamRequest(
                                courseId, null, "امتحان مستقبلي", null, futureStart, futureEnd, 60, 1, ExamResultPolicy.IMMEDIATE, false, BigDecimal.ZERO
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID upcomingExamId = UUID.fromString(objectMapper.readTree(upcomingExamRes.getResponse().getContentAsString()).at("/data/id").asText());
        mockMvc.perform(post("/api/v1/teacher/assessments/" + upcomingExamId + "/questions")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AddExamQuestionRequest(qId, null, 0))))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/v1/teacher/assessments/" + upcomingExamId + "/publish")
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isOk());

        // Student tries to enter UPCOMING exam -> 403 FORBIDDEN (ASM-007)
        mockMvc.perform(get("/api/v1/student/courses/" + courseId + "/assessments/" + upcomingExamId + "/enter")
                        .header("Authorization", "Bearer " + enrolledStudentToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ASM-007"))
                .andExpect(jsonPath("$.message", containsString("has not opened yet")));

        // 3. Exam B: OPEN (starts 10 mins ago, ends in 50 mins)
        // Need to insert with valid past start or update window before publishing
        Instant openStart = now.minus(10, ChronoUnit.MINUTES);
        Instant openEnd = now.plus(50, ChronoUnit.MINUTES);
        MvcResult openExamRes = mockMvc.perform(post("/api/v1/teacher/assessments/exams")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateExamRequest(
                                courseId, null, "امتحان متاح حالياً", null, openStart, openEnd, 45, 1, ExamResultPolicy.IMMEDIATE, false, BigDecimal.ZERO
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID openExamId = UUID.fromString(objectMapper.readTree(openExamRes.getResponse().getContentAsString()).at("/data/id").asText());
        mockMvc.perform(post("/api/v1/teacher/assessments/" + openExamId + "/questions")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AddExamQuestionRequest(qId, null, 0))))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/v1/teacher/assessments/" + openExamId + "/publish")
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isOk());

        // Enrolled student enters OPEN exam -> 200 OK with server-time and windowState=OPEN
        mockMvc.perform(get("/api/v1/student/courses/" + courseId + "/assessments/" + openExamId + "/enter")
                        .header("Authorization", "Bearer " + enrolledStudentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.windowState").value("OPEN"))
                .andExpect(jsonPath("$.data.questionCount").value(1))
                .andExpect(jsonPath("$.data.totalMarks").value(5.0));

        // 4. Exam C: CLOSED (ended 5 minutes ago)
        // Set endsAt in the past directly in DB for closed window simulation
        jdbcTemplate.update("UPDATE exams SET starts_at = ?, ends_at = ? WHERE id = ?",
                java.sql.Timestamp.from(now.minus(60, ChronoUnit.MINUTES)),
                java.sql.Timestamp.from(now.minus(5, ChronoUnit.MINUTES)),
                openExamId);

        // Student tries to enter CLOSED exam -> 403 FORBIDDEN (ASM-007)
        mockMvc.perform(get("/api/v1/student/courses/" + courseId + "/assessments/" + openExamId + "/enter")
                        .header("Authorization", "Bearer " + enrolledStudentToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ASM-007"))
                .andExpect(jsonPath("$.message", containsString("is closed")));

        // 5. Unenrolled student calling /enter -> 403 BIZ-004
        mockMvc.perform(get("/api/v1/student/courses/" + courseId + "/assessments/" + openExamId + "/enter")
                        .header("Authorization", "Bearer " + unenrolledStudentToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("BIZ-004"));
    }
}
