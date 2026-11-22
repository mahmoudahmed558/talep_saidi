package com.elsaidi.TalebSaidi.assessment.api;

import com.elsaidi.TalebSaidi.assessment.domain.ExplanationPolicy;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionDifficulty;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionType;
import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.common.security.StaffPermission;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.identity.api.LoginRequest;
import com.elsaidi.TalebSaidi.identity.api.UserAccountView;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.GradeLevel;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.teacherspace.api.AddStaffRequest;
import com.elsaidi.TalebSaidi.teacherspace.api.CreateTeacherSpaceRequest;
import com.elsaidi.TalebSaidi.teacherspace.api.ModifyStaffPermissionsRequest;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@EnabledIf("isPostgres18Available")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@DisplayName("ASM-001 & ASM-002: Question Bank CRUD, Versioning, RBAC (QUESTION_WRITE) & Multi-Tenant Integration Tests")
class QuestionBankApiIntegrationTest {

    private static Postgres18TestServer postgres;

    @Autowired private WebApplicationContext webApplicationContext;
    @Autowired private UserLifecycleService userLifecycleService;
    @Autowired private PasswordHashService passwordHashService;
    @Autowired private RateLimitStore rateLimitStore;
    @Autowired private JdbcTemplate jdbcTemplate;

    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

    private static boolean fixtureReady = false;
    private static UUID teacherAId;
    private static String teacherAToken;
    private static UUID teacherBId;
    private static String teacherBToken;
    private static UUID modWithQuestionWriteId;
    private static String modWithQuestionWriteToken;
    private static String modWithoutQuestionWriteToken;
    private static String studentToken;
    private static String supportToken;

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
            String pass = "Question#Test2026";
            String hash = passwordHashService.hash(pass);
            String runId = String.format(java.util.Locale.ROOT, "%06d", Math.abs(UUID.randomUUID().hashCode() % 900000) + 100000);

            userLifecycleService.createAccount("010" + runId + "01", "qb-admin" + runId + "@test.com", hash, "Super Admin", UserRole.SUPER_ADMIN, true);
            String adminToken = loginAndGetToken("010" + runId + "01", pass);

            UserAccountView ta = userLifecycleService.createAccount("010" + runId + "02", "qb-ta" + runId + "@test.com", hash, "الأستاذ سامح", UserRole.TEACHER, true);
            teacherAId = ta.id();
            teacherAToken = loginAndGetToken("010" + runId + "02", pass);

            UserAccountView tb = userLifecycleService.createAccount("010" + runId + "03", "qb-tb" + runId + "@test.com", hash, "الأستاذ وليد", UserRole.TEACHER, true);
            teacherBId = tb.id();
            teacherBToken = loginAndGetToken("010" + runId + "03", pass);

            UserAccountView modQ = userLifecycleService.createAccount("010" + runId + "04", "qb-modq" + runId + "@test.com", hash, "مساعد بنك الأسئلة", UserRole.MODERATOR, true);
            modWithQuestionWriteId = modQ.id();

            UserAccountView modNoQ = userLifecycleService.createAccount("010" + runId + "05", "qb-modnoq" + runId + "@test.com", hash, "مساعد بدون صلاحية أسئلة", UserRole.MODERATOR, true);

            userLifecycleService.createStudentAccount("010" + runId + "06", "qb-st" + runId + "@test.com", hash, "طالب ثانوي", GradeLevel.SEC_3, "المنيا", "01066661111", true);
            studentToken = loginAndGetToken("010" + runId + "06", pass);

            userLifecycleService.createAccount("010" + runId + "07", "qb-sup" + runId + "@test.com", hash, "دعم فني", UserRole.SUPPORT, true);
            supportToken = loginAndGetToken("010" + runId + "07", pass);

            mockMvc.perform(post("/api/v1/admin/teachers")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                    teacherAId, "مستر سامح فيزياء", "sameh-phys-" + runId, "فيزياء", "نبذة", 5000, 10))))
                    .andExpect(status().isCreated());

            mockMvc.perform(post("/api/v1/admin/teachers")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                    teacherBId, "مستر وليد كيمياء", "waleed-chem-" + runId, "كيمياء", "نبذة", 5000, 10))))
                    .andExpect(status().isCreated());

            // Assign Moderator WITH QUESTION_WRITE
            mockMvc.perform(post("/api/v1/teacher/staff")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new AddStaffRequest(modWithQuestionWriteId))))
                    .andExpect(status().isCreated());
            mockMvc.perform(post("/api/v1/teacher/staff/" + modWithQuestionWriteId + "/permissions/grant")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new ModifyStaffPermissionsRequest(Set.of(StaffPermission.QUESTION_WRITE)))))
                    .andExpect(status().isOk());
            modWithQuestionWriteToken = loginAndGetToken("010" + runId + "04", pass);

            // Assign Moderator WITHOUT QUESTION_WRITE (only CONTENT_WRITE)
            mockMvc.perform(post("/api/v1/teacher/staff")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new AddStaffRequest(modNoQ.id()))))
                    .andExpect(status().isCreated());
            mockMvc.perform(post("/api/v1/teacher/staff/" + modNoQ.id() + "/permissions/grant")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new ModifyStaffPermissionsRequest(Set.of(StaffPermission.CONTENT_WRITE)))))
                    .andExpect(status().isOk());
            modWithoutQuestionWriteToken = loginAndGetToken("010" + runId + "05", pass);

            fixtureReady = true;
        }
    }

    @Test
    @Order(1)
    @DisplayName("ASM-001/002: Teacher & authorized Moderator create MCQ_SINGLE, MCQ_MULTI, TRUE_FALSE, and ESSAY questions with scoring metadata & JSONB tags")
    void createAllQuestionTypesAndVerifyMetadata() throws Exception {
        // 1. Teacher creates MCQ_SINGLE
        CreateQuestionRequest mcqReq = new CreateQuestionRequest(
                QuestionType.MCQ_SINGLE,
                "قانون أوم يربط بين فرق الجهد وشدة التيار والمقاومة بالصيغة:",
                "questions/ohm.png",
                new BigDecimal("2.00"),
                "V = I * R",
                ExplanationPolicy.AFTER_RESULTS_RELEASE,
                "الكهربية",
                "فيزياء",
                QuestionDifficulty.EASY,
                List.of("Ohm-Law", "Electricity"),
                List.of(
                        new QuestionOptionRequest("V = I * R", true, 0),
                        new QuestionOptionRequest("V = I / R", false, 1),
                        new QuestionOptionRequest("R = V * I", false, 2),
                        new QuestionOptionRequest("I = R / V", false, 3)
                )
        );

        MvcResult mcqRes = mockMvc.perform(post("/api/v1/teacher/questions")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(mcqReq)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.teacherId").value(teacherAId.toString()))
                .andExpect(jsonPath("$.data.type").value("MCQ_SINGLE"))
                .andExpect(jsonPath("$.data.version").value(0))
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.tags[0]").value("ohm-law"))
                .andExpect(jsonPath("$.data.options.length()").value(4))
                .andExpect(jsonPath("$.data.scoringMetadata.autoGradable").value(true))
                .andExpect(jsonPath("$.data.scoringMetadata.scoringMode").value("EXACT_SINGLE_MATCH"))
                .andExpect(jsonPath("$.data.scoringMetadata.correctOptionCount").value(1))
                .andReturn();
        mcqQuestionId = UUID.fromString(objectMapper.readTree(mcqRes.getResponse().getContentAsString()).at("/data/id").asText());

        // 2. Teacher creates TRUE_FALSE
        CreateQuestionRequest tfReq = new CreateQuestionRequest(
                QuestionType.TRUE_FALSE,
                "توصيل المقاومات على التوازي يقلل من المقاومة المكافئة.",
                null,
                new BigDecimal("1.00"),
                "المقاومة المكافئة أقل من أصغر مقاومة.",
                ExplanationPolicy.AFTER_SUBMISSION,
                "الكهربية",
                "فيزياء",
                QuestionDifficulty.EASY,
                List.of("circuits"),
                List.of(
                        new QuestionOptionRequest("صح", true, 0),
                        new QuestionOptionRequest("خطأ", false, 1)
                )
        );
        mockMvc.perform(post("/api/v1/teacher/questions")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(tfReq)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.type").value("TRUE_FALSE"))
                .andExpect(jsonPath("$.data.scoringMetadata.autoGradable").value(true));

        // 3. Moderator WITH QUESTION_WRITE creates ESSAY under Teacher A's space
        CreateQuestionRequest essayReq = new CreateQuestionRequest(
                QuestionType.ESSAY,
                "استنتج العلاقة الرياضية للمقاومة المكافئة لثلاث مقاومات متصلة على التوازي.",
                null,
                new BigDecimal("5.00"),
                "نموذج التصحيح: 1/Req = 1/R1 + 1/R2 + 1/R3",
                ExplanationPolicy.NEVER,
                "الدوائر الكهربية",
                "فيزياء",
                QuestionDifficulty.HARD,
                List.of("derivation", "electricity"),
                List.of()
        );
        MvcResult essayRes = mockMvc.perform(post("/api/v1/teacher/questions")
                        .header("Authorization", "Bearer " + modWithQuestionWriteToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(essayReq)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.teacherId").value(teacherAId.toString()))
                .andExpect(jsonPath("$.data.createdBy").value(modWithQuestionWriteId.toString()))
                .andExpect(jsonPath("$.data.type").value("ESSAY"))
                .andExpect(jsonPath("$.data.options.length()").value(0))
                .andExpect(jsonPath("$.data.scoringMetadata.autoGradable").value(false))
                .andExpect(jsonPath("$.data.scoringMetadata.requiresManualGrading").value(true))
                .andExpect(jsonPath("$.data.scoringMetadata.scoringMode").value("MANUAL_RUBRIC"))
                .andReturn();
        essayQuestionId = UUID.fromString(objectMapper.readTree(essayRes.getResponse().getContentAsString()).at("/data/id").asText());

        // 4. Teacher creates MCQ_MULTI
        CreateQuestionRequest multiReq = new CreateQuestionRequest(
                QuestionType.MCQ_MULTI,
                "اختر جميع الكميات الفيزيائية المتجهة:",
                null,
                new BigDecimal("3.00"),
                "السرعة والقوة كميات متجهة.",
                ExplanationPolicy.AFTER_RESULTS_RELEASE,
                "الميكانيكا",
                "فيزياء",
                QuestionDifficulty.MEDIUM,
                List.of("mechanics"),
                List.of(
                        new QuestionOptionRequest("القوة", true, 0),
                        new QuestionOptionRequest("الكتلة", false, 1),
                        new QuestionOptionRequest("السرعة المتجهة", true, 2)
                )
        );
        mockMvc.perform(post("/api/v1/teacher/questions")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(multiReq)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.scoringMetadata.scoringMode").value("EXACT_MULTI_MATCH"))
                .andExpect(jsonPath("$.data.scoringMetadata.correctOptionCount").value(2));
    }

    @Test
    @Order(2)
    @DisplayName("ASM-002: Update increments optimistic version, rejects stale expectedVersion (409 BIZ-001), supports archive/restore, and logs audit_log")
    void updateOptimisticLockingArchiveRestoreAndAudit() throws Exception {
        UpdateQuestionRequest updateReq = new UpdateQuestionRequest(
                QuestionType.MCQ_SINGLE,
                "قانون أوم المحدّث للدائرة المغلقة:",
                "questions/ohm-v2.png",
                new BigDecimal("3.00"),
                "V = I * R (محدّث)",
                ExplanationPolicy.AFTER_SUBMISSION,
                "الكهربية",
                "فيزياء",
                QuestionDifficulty.MEDIUM,
                List.of("ohm-law", "updated"),
                List.of(
                        new QuestionOptionRequest("V = I * R", true, 0),
                        new QuestionOptionRequest("V = I / R", false, 1)
                ),
                0L
        );

        // Update with matching expectedVersion=0 -> version increments to 1
        mockMvc.perform(put("/api/v1/teacher/questions/" + mcqQuestionId)
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(1))
                .andExpect(jsonPath("$.data.marks").value(3.0))
                .andExpect(jsonPath("$.data.options.length()").value(2));

        // Stale update with expectedVersion=0 -> 409 CONCURRENCY_CONFLICT (BIZ-001)
        mockMvc.perform(put("/api/v1/teacher/questions/" + mcqQuestionId)
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateReq)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BIZ-001"));

        // Archive question
        mockMvc.perform(patch("/api/v1/teacher/questions/" + essayQuestionId + "/archive")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ARCHIVED"));

        // Updating archived question is rejected (400 ASM-002)
        UpdateQuestionRequest archivedUpdate = new UpdateQuestionRequest(
                QuestionType.ESSAY, "محاولة تعديل مؤرشف", null, BigDecimal.TEN,
                null, ExplanationPolicy.NEVER, null, null, QuestionDifficulty.HARD, List.of(), List.of(), null);
        mockMvc.perform(put("/api/v1/teacher/questions/" + essayQuestionId)
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(archivedUpdate)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ASM-002"));

        // Restore question
        mockMvc.perform(patch("/api/v1/teacher/questions/" + essayQuestionId + "/restore")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));

        // Audit log verification (and ZERO answer keys leaked in audit metadata)
        List<Map<String, Object>> audits = jdbcTemplate.queryForList(
                "SELECT action, meta::text AS meta_text FROM audit_log WHERE entity_type = 'QUESTION' AND entity_id = ? ORDER BY id ASC",
                essayQuestionId.toString());
        assertThat(audits).extracting(r -> (String) r.get("action"))
                .containsExactly("QUESTION_CREATED", "QUESTION_ARCHIVED", "QUESTION_RESTORED");
        assertThat((String) audits.get(0).get("meta_text")).doesNotContain("نموذج التصحيح");
    }

    @Test
    @Order(3)
    @DisplayName("ASM-002: Scoped list filters by type, difficulty, JSONB tag, topic, q and isolates Teacher B completely")
    void scopedFilteringAndMultiTenantIsolation() throws Exception {
        // Teacher A sees all 4 active questions
        mockMvc.perform(get("/api/v1/teacher/questions")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(4));

        // Filter by JSONB tag=electricity -> finds 1 (essay) since mcq tags were updated to [ohm-law, updated]
        mockMvc.perform(get("/api/v1/teacher/questions")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .queryParam("tag", "electricity"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].id").value(essayQuestionId.toString()));

        // Filter by type=MCQ_MULTI & difficulty=MEDIUM
        mockMvc.perform(get("/api/v1/teacher/questions")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .queryParam("type", "MCQ_MULTI")
                        .queryParam("difficulty", "MEDIUM"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(1));

        // Filter by Arabic search query q=أوم
        mockMvc.perform(get("/api/v1/teacher/questions")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .queryParam("q", "أوم"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].id").value(mcqQuestionId.toString()));

        // Teacher B's Question Bank is 100% isolated (0 items, cannot read/mutate Teacher A's IDs -> 404 ASM-001)
        mockMvc.perform(get("/api/v1/teacher/questions")
                        .header("Authorization", "Bearer " + teacherBToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(0));

        mockMvc.perform(get("/api/v1/teacher/questions/" + mcqQuestionId)
                        .header("Authorization", "Bearer " + teacherBToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ASM-001"));
    }

    @Test
    @Order(4)
    @DisplayName("ASM-002: RBAC strictly denies Student, Support, and Moderator without QUESTION_WRITE (403); invalid structures return 400 ASM-003")
    void rbacGuardsAndValidationRejections() throws Exception {
        // Student NEVER allowed to access Question Bank
        mockMvc.perform(get("/api/v1/teacher/questions")
                        .header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/teacher/questions/" + mcqQuestionId)
                        .header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isForbidden());

        // Support NEVER allowed
        mockMvc.perform(get("/api/v1/teacher/questions")
                        .header("Authorization", "Bearer " + supportToken))
                .andExpect(status().isForbidden());

        // Moderator WITHOUT QUESTION_WRITE (has CONTENT_WRITE only) -> 403 on read & write
        mockMvc.perform(get("/api/v1/teacher/questions")
                        .header("Authorization", "Bearer " + modWithoutQuestionWriteToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/teacher/questions")
                        .header("Authorization", "Bearer " + modWithoutQuestionWriteToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"ESSAY\",\"prompt\":\"Denied\",\"marks\":1.00,\"options\":[]}"))
                .andExpect(status().isForbidden());

        // Invalid domain structure (ESSAY with options) -> 400 ASM-003
        mockMvc.perform(post("/api/v1/teacher/questions")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"ESSAY\",\"prompt\":\"Bad essay\",\"marks\":5.00,\"options\":[{\"text\":\"A\",\"correct\":true}]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ASM-003"));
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
