package com.elsaidi.TalebSaidi.teacherspace.api;

import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.common.security.StaffPermission;
import com.elsaidi.TalebSaidi.common.security.TenantContext;
import com.elsaidi.TalebSaidi.common.security.TenantDatabaseSessionHelper;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.identity.api.LoginRequest;
import com.elsaidi.TalebSaidi.identity.api.UserAccountView;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.GradeLevel;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.media.application.ActiveMediaSessionRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.time.Instant;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Automated Cross-Tenant Isolation Matrix (TEN-004, final.pdf §12.5 p. 99).
 *
 * <p>Guarantees two critical security properties:
 * <ol>
 *   <li><strong>Completeness guard:</strong> Dynamically inspects Spring's {@link RequestMappingHandlerMapping}
 *       for EVERY endpoint under {@code /api/v1/teacher/**}; adding any new teacher-space endpoint without
 *       registering it in this matrix causes the test suite to fail immediately.</li>
 *   <li><strong>Zero cross-tenant leakage:</strong> Verifies that Teacher B and Moderator B (even with FULL
 *       permissions and spoofed headers/query params) NEVER access or mutate Teacher A's resources.</li>
 * </ol></p>
 */
@SpringBootTest
@EnabledIf("isPostgres18Available")
class CrossTenantMatrixIntegrationTest {

    private static Postgres18TestServer postgres;

    @Autowired private WebApplicationContext webApplicationContext;
    @Autowired @Qualifier("requestMappingHandlerMapping") private RequestMappingHandlerMapping handlerMapping;
    @Autowired private UserLifecycleService userLifecycleService;
    @Autowired private PasswordHashService passwordHashService;
    @Autowired private RateLimitStore rateLimitStore;
    @Autowired private TenantDatabaseSessionHelper tenantDbSessionHelper;
    @Autowired private TransactionTemplate transactionTemplate;
    @Autowired private ActiveMediaSessionRegistry activeMediaSessionRegistry;

    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper();

    // Shared two-tenant fixture initialized once against Postgres18TestServer
    private static boolean fixtureReady = false;
    private static UUID teacherAId;
    private static UUID moderatorAId;
    private static UUID teacherBId;
    private static UUID moderatorBId;
    private static UUID teacherACourseId;
    private static UUID teacherASectionId;
    private static UUID teacherALessonId;
    private static UUID teacherALessonAttachmentId;
    private static UUID teacherALearningPathId;
    private static UUID teacherAVideoAssetId;
    private static UUID teacherAActivationBatchId;
    private static UUID teacherAQuestionGroupId;
    private static UUID teacherAQuestionId;
    private static UUID teacherAAssessmentId;
    private static Long teacherAExamQuestionId;
    private static String teacherAToken;
    private static String moderatorAToken;
    private static String teacherBToken;
    private static String moderatorBToken;
    private static String studentToken;
    private static String supportToken;

    private static final String TENANT_A_SECRET_NAME = "SECRET_TEACHER_ALPHA_NAME";
    private static final String TENANT_A_SLUG = "tenant-alpha-secret";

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
            String pass = "TenantMatrix#2026";
            String hash = passwordHashService.hash(pass);

            userLifecycleService.createAccount("01055441101", "mx-admin@test.com", hash, "Admin", UserRole.SUPER_ADMIN, true);
            String adminToken = loginAndGetToken("01055441101", pass);

            UserAccountView tA = userLifecycleService.createAccount("01055441102", "mx-ta@test.com", hash, "Teacher A", UserRole.TEACHER, true);
            teacherAId = tA.id();
            teacherAToken = loginAndGetToken("01055441102", pass);

            UserAccountView mA = userLifecycleService.createAccount("01055441103", "mx-ma@test.com", hash, "Moderator A", UserRole.MODERATOR, true);
            moderatorAId = mA.id();
            moderatorAToken = loginAndGetToken("01055441103", pass);

            UserAccountView tB = userLifecycleService.createAccount("01055441104", "mx-tb@test.com", hash, "Teacher B", UserRole.TEACHER, true);
            teacherBId = tB.id();
            teacherBToken = loginAndGetToken("01055441104", pass);

            UserAccountView mB = userLifecycleService.createAccount("01055441105", "mx-mb@test.com", hash, "Moderator B", UserRole.MODERATOR, true);
            moderatorBId = mB.id();
            moderatorBToken = loginAndGetToken("01055441105", pass);

            userLifecycleService.createStudentAccount("01055441106", null, hash, "Student", GradeLevel.SEC_3, "أسيوط", null, true);
            studentToken = loginAndGetToken("01055441106", pass);

            userLifecycleService.createAccount("01055441107", "mx-sup@test.com", hash, "Support", UserRole.SUPPORT, true);
            supportToken = loginAndGetToken("01055441107", pass);

            // Provision Tenant A & Tenant B spaces
            mockMvc.perform(post("/api/v1/admin/teachers")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                    teacherAId, TENANT_A_SECRET_NAME, TENANT_A_SLUG, "فيزياء", "سر أستاذ أ", 5000, 5))))
                    .andExpect(status().isCreated());

            mockMvc.perform(post("/api/v1/admin/teachers")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                    teacherBId, "TEACHER_BETA_NAME", "tenant-beta", "كيمياء", "نبذة أستاذ ب", 5000, 5))))
                    .andExpect(status().isCreated());

            // Bind Moderator A -> Teacher A (FULL bundle) and Moderator B -> Teacher B (FULL bundle)
            mockMvc.perform(post("/api/v1/teacher/staff")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new AddStaffRequest(moderatorAId))))
                    .andExpect(status().isCreated());
            mockMvc.perform(put("/api/v1/teacher/staff/" + moderatorAId + "/permissions/bundle/FULL")
                            .header("Authorization", "Bearer " + teacherAToken))
                    .andExpect(status().isOk());

            mockMvc.perform(post("/api/v1/teacher/staff")
                            .header("Authorization", "Bearer " + teacherBToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new AddStaffRequest(moderatorBId))))
                    .andExpect(status().isCreated());
            mockMvc.perform(put("/api/v1/teacher/staff/" + moderatorBId + "/permissions/bundle/FULL")
                            .header("Authorization", "Bearer " + teacherBToken))
                    .andExpect(status().isOk());

            // Seed Tenant A course + section for cross-tenant catalog matrix tests
            MvcResult courseRes = mockMvc.perform(post("/api/v1/teacher/courses")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"title\":\"Tenant A Physics Course\",\"slug\":\"tenant-a-physics\",\"gradeLevel\":\"SEC_3\",\"priceMinor\":15000}"))
                    .andExpect(status().isCreated())
                    .andReturn();
            teacherACourseId = UUID.fromString(objectMapper.readTree(courseRes.getResponse().getContentAsString()).at("/data/id").asText());

            MvcResult secRes = mockMvc.perform(post("/api/v1/teacher/courses/" + teacherACourseId + "/sections")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"title\":\"Tenant A Section 1\"}"))
                    .andExpect(status().isCreated())
                    .andReturn();
            teacherASectionId = UUID.fromString(objectMapper.readTree(secRes.getResponse().getContentAsString()).at("/data/id").asText());

            MvcResult pathRes = mockMvc.perform(post("/api/v1/teacher/learning-paths")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"title\":\"Tenant A Learning Path\",\"description\":\"Physics path\"}"))
                    .andExpect(status().isCreated())
                    .andReturn();
            teacherALearningPathId = UUID.fromString(objectMapper.readTree(pathRes.getResponse().getContentAsString()).at("/data/id").asText());

            // Seed Tenant A video asset for cross-tenant media matrix tests (MED-003)
            MvcResult videoRes = mockMvc.perform(post("/api/v1/teacher/videos/uploads")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"title\":\"Tenant A Physics Video 1\"}"))
                    .andExpect(status().isCreated())
                    .andReturn();
            teacherAVideoAssetId = UUID.fromString(objectMapper.readTree(videoRes.getResponse().getContentAsString()).at("/data/assetId").asText());

            // Seed Tenant A lesson and attachment for cross-tenant lesson matrix tests (CAT-003, CAT-006)
            MvcResult lessonRes = mockMvc.perform(post("/api/v1/teacher/courses/" + teacherACourseId + "/sections/" + teacherASectionId + "/lessons")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"title\":\"Tenant A Physics Lesson 1\",\"freePreview\":true}"))
                    .andExpect(status().isCreated())
                    .andReturn();
            teacherALessonId = UUID.fromString(objectMapper.readTree(lessonRes.getResponse().getContentAsString()).at("/data/id").asText());

            MvcResult attachRes = mockMvc.perform(post("/api/v1/teacher/courses/" + teacherACourseId + "/lessons/" + teacherALessonId + "/attachments")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"fileKey\":\"attachments/a/notes.pdf\",\"fileName\":\"notes.pdf\",\"contentType\":\"application/pdf\",\"sizeBytes\":1024}"))
                    .andExpect(status().isCreated())
                    .andReturn();
            teacherALessonAttachmentId = UUID.fromString(objectMapper.readTree(attachRes.getResponse().getContentAsString()).at("/data/id").asText());

            // Seed Tenant A activation code batch for cross-tenant matrix tests (ENR-002)
            MvcResult batchRes = mockMvc.perform(post("/api/v1/teacher/activation-batches")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"courseId\":\"" + teacherACourseId + "\",\"quantity\":5,\"note\":\"Tenant A batch\"}"))
                    .andExpect(status().isCreated())
                    .andReturn();
            teacherAActivationBatchId = UUID.fromString(objectMapper.readTree(batchRes.getResponse().getContentAsString()).at("/data/id").asText());

            // Create a Question Group & Question Bank item for Tenant A (ASM-001, ASM-002, Wave 06 ISS-06)
            MvcResult qGroupRes = mockMvc.perform(post("/api/v1/teacher/question-groups")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"name\":\"Tenant A Confidential Group\",\"tag\":\"physics-a\",\"defaultType\":\"TRUE_FALSE\",\"defaultDifficulty\":\"MEDIUM\",\"defaultMarks\":2.00}"))
                    .andExpect(status().isCreated())
                    .andReturn();
            teacherAQuestionGroupId = UUID.fromString(objectMapper.readTree(qGroupRes.getResponse().getContentAsString()).at("/data/id").asText());

            MvcResult questionRes = mockMvc.perform(post("/api/v1/teacher/questions")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"type\":\"TRUE_FALSE\",\"prompt\":\"Tenant A Confidential Question\",\"marks\":2.00,\"groupId\":\"" + teacherAQuestionGroupId + "\",\"options\":[{\"text\":\"صح\",\"correct\":true},{\"text\":\"خطأ\",\"correct\":false}]}"))
                    .andExpect(status().isCreated())
                    .andReturn();
            teacherAQuestionId = UUID.fromString(objectMapper.readTree(questionRes.getResponse().getContentAsString()).at("/data/id").asText());

            // Create a Homework assessment for Tenant A (ASM-003, ASM-004)
            MvcResult assessmentRes = mockMvc.perform(post("/api/v1/teacher/assessments/homeworks")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"courseId\":\"" + teacherACourseId + "\",\"lessonId\":\"" + teacherALessonId + "\",\"title\":\"Tenant A Homework\",\"maxAttempts\":3}"))
                    .andExpect(status().isCreated())
                    .andReturn();
            teacherAAssessmentId = UUID.fromString(objectMapper.readTree(assessmentRes.getResponse().getContentAsString()).at("/data/id").asText());

            // Add a question to Tenant A assessment (ASM-005)
            MvcResult addQRes = mockMvc.perform(post("/api/v1/teacher/assessments/" + teacherAAssessmentId + "/questions")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"questionId\":\"" + teacherAQuestionId + "\"}"))
                    .andExpect(status().isCreated())
                    .andReturn();
            teacherAExamQuestionId = objectMapper.readTree(addQRes.getResponse().getContentAsString()).at("/data/id").asLong();

            fixtureReady = true;
        }
    }

    /**
     * Canonical registry of EVERY endpoint currently mounted under {@code /api/v1/teacher/**}.
     * Comparing discovered mappings against this set guarantees no new teacher-space endpoint
     * can ever be shipped without explicit cross-tenant matrix coverage (final.pdf §12.5 rule 5).
     */
    private static final Set<String> REGISTERED_TEACHER_ENDPOINTS = Set.of(
            // Self-scoped identity endpoints (ID-011)
            "GET /api/v1/teacher/me",
            "GET /api/v1/teacher/owner-profile",
            // Self-scoped teacher space & staff management endpoints (TEN-001, TEN-002, TEN-005, TEN-006, TEN-008)
            "GET /api/v1/teacher/dashboard",
            "GET /api/v1/teacher/profile",
            "GET /api/v1/teacher/quotas",
            "PUT /api/v1/teacher/profile",
            "GET /api/v1/teacher/staff",
            "GET /api/v1/teacher/team",
            "POST /api/v1/teacher/staff",
            "POST /api/v1/teacher/staff/invite",
            "PATCH /api/v1/teacher/staff/{staffUserId}/disable",
            "PATCH /api/v1/teacher/staff/{staffUserId}/enable",
            // Permission catalog & per-staff permission endpoints (TEN-003)
            "GET /api/v1/teacher/staff/permissions/catalog",
            "GET /api/v1/teacher/staff/{staffUserId}/permissions",
            "POST /api/v1/teacher/staff/{staffUserId}/permissions/grant",
            "POST /api/v1/teacher/staff/{staffUserId}/permissions/revoke",
            "PUT /api/v1/teacher/staff/{staffUserId}/permissions",
            "PUT /api/v1/teacher/staff/{staffUserId}/permissions/bundle/{bundle}",
            // Tenant scope & explicit cross-tenant guard endpoints (TEN-004)
            "GET /api/v1/teacher/scope",
            "GET /api/v1/teacher/spaces/{teacherId}/profile",
            "GET /api/v1/teacher/spaces/{teacherId}/access-check/{permission}",
            // Catalog Course endpoints (CAT-001, CAT-006)
            "POST /api/v1/teacher/courses",
            "GET /api/v1/teacher/courses",
            "GET /api/v1/teacher/courses/{courseId}",
            "PUT /api/v1/teacher/courses/{courseId}",
            "POST /api/v1/teacher/courses/{courseId}/submit",
            "POST /api/v1/teacher/courses/{courseId}/approve",
            "POST /api/v1/teacher/courses/{courseId}/reject",
            "POST /api/v1/teacher/courses/{courseId}/publish",
            "POST /api/v1/teacher/courses/{courseId}/direct-publish",
            "POST /api/v1/teacher/courses/{courseId}/cover",
            "PATCH /api/v1/teacher/courses/{courseId}/archive",
            "PATCH /api/v1/teacher/courses/{courseId}/restore",
            // Catalog Section endpoints (CAT-002)
            "GET /api/v1/teacher/courses/{courseId}/sections",
            "POST /api/v1/teacher/courses/{courseId}/sections",
            "PUT /api/v1/teacher/courses/{courseId}/sections/{sectionId}",
            "PUT /api/v1/teacher/courses/{courseId}/sections/reorder",
            "PATCH /api/v1/teacher/courses/{courseId}/sections/{sectionId}/hide",
            "PATCH /api/v1/teacher/courses/{courseId}/sections/{sectionId}/unhide",
            "POST /api/v1/teacher/courses/{courseId}/sections/{sectionId}/move",
            // Catalog Lesson, Resource & Workflow endpoints (CAT-003, CAT-006)
            "POST /api/v1/teacher/courses/{courseId}/sections/{sectionId}/lessons",
            "GET /api/v1/teacher/courses/{courseId}/lessons",
            "GET /api/v1/teacher/courses/{courseId}/lessons/{lessonId}",
            "PUT /api/v1/teacher/courses/{courseId}/lessons/{lessonId}",
            "PUT /api/v1/teacher/courses/{courseId}/sections/{sectionId}/lessons/reorder",
            "POST /api/v1/teacher/courses/{courseId}/lessons/{lessonId}/attachments",
            "POST /api/v1/teacher/courses/{courseId}/lessons/{lessonId}/attachments/upload",
            "POST /api/v1/teacher/courses/{courseId}/lessons/{lessonId}/attachments/{attachmentId}/ticket",
            "POST /api/v1/teacher/courses/{courseId}/lessons/{lessonId}/thumbnail",
            "GET /api/v1/teacher/courses/{courseId}/lessons/{lessonId}/attachments",
            "DELETE /api/v1/teacher/courses/{courseId}/lessons/{lessonId}/attachments/{attachmentId}",
            "POST /api/v1/teacher/courses/{courseId}/lessons/{lessonId}/submit",
            "POST /api/v1/teacher/courses/{courseId}/lessons/{lessonId}/approve",
            "POST /api/v1/teacher/courses/{courseId}/lessons/{lessonId}/reject",
            "POST /api/v1/teacher/courses/{courseId}/lessons/{lessonId}/publish",
            "POST /api/v1/teacher/courses/{courseId}/lessons/{lessonId}/direct-publish",
            "DELETE /api/v1/teacher/courses/{courseId}/lessons/{lessonId}",
            "PATCH /api/v1/teacher/courses/{courseId}/lessons/{lessonId}/restore",
            // Catalog Learning Path endpoints (CAT-004, CAT-006)
            "POST /api/v1/teacher/learning-paths",
            "GET /api/v1/teacher/learning-paths",
            "GET /api/v1/teacher/learning-paths/{id}",
            "PUT /api/v1/teacher/learning-paths/{id}",
            "PUT /api/v1/teacher/learning-paths/{id}/courses",
            "PUT /api/v1/teacher/learning-paths/{id}/courses/reorder",
            "POST /api/v1/teacher/learning-paths/{id}/courses",
            "DELETE /api/v1/teacher/learning-paths/{id}/courses/{courseId}",
            "POST /api/v1/teacher/learning-paths/{id}/submit",
            "POST /api/v1/teacher/learning-paths/{id}/approve",
            "POST /api/v1/teacher/learning-paths/{id}/reject",
            "PATCH /api/v1/teacher/learning-paths/{id}/publish",
            "POST /api/v1/teacher/learning-paths/{id}/direct-publish",
            "PATCH /api/v1/teacher/learning-paths/{id}/archive",
            "PATCH /api/v1/teacher/learning-paths/{id}/restore",
            // Media Video endpoints (MED-003)
            "POST /api/v1/teacher/videos/uploads",
            "POST /api/v1/teacher/videos/{assetId}/retry-upload",
            "POST /api/v1/teacher/videos/{assetId}/cancel-upload",
            "POST /api/v1/teacher/videos/{assetId}/preview-playback",
            "GET /api/v1/teacher/videos",
            "GET /api/v1/teacher/videos/{assetId}",
            // Teacher Enrollment Management endpoints (ENR-001, ENR-005, TEN-003)
            "GET /api/v1/teacher/enrollments",
            "GET /api/v1/teacher/courses/{courseId}/enrollments",
            "POST /api/v1/teacher/courses/{courseId}/enrollments/manual",
            "PATCH /api/v1/teacher/courses/{courseId}/enrollments/students/{studentId}/suspend",
            "PATCH /api/v1/teacher/courses/{courseId}/enrollments/students/{studentId}/reactivate",
            "PATCH /api/v1/teacher/courses/{courseId}/enrollments/students/{studentId}/revoke",
            "PATCH /api/v1/teacher/courses/{courseId}/enrollments/students/{studentId}/expiration",
            // Activation Code Batch & Export endpoints (ENR-002, ENR-004, BR-02 TEACHER owner only)
            "POST /api/v1/teacher/activation-batches",
            "GET /api/v1/teacher/activation-batches",
            "GET /api/v1/teacher/activation-batches/{batchId}",
            "POST /api/v1/teacher/activation-batches/{batchId}/export",
            "POST /api/v1/teacher/activation-batches/export",
            // Assessment Question Groups, Batch & Smart Extraction endpoints (Wave 06 ISS-06, QUESTION_WRITE)
            "POST /api/v1/teacher/question-groups",
            "GET /api/v1/teacher/question-groups",
            "GET /api/v1/teacher/question-groups/{groupId}",
            "PUT /api/v1/teacher/question-groups/{groupId}",
            "PATCH /api/v1/teacher/question-groups/{groupId}/archive",
            "PATCH /api/v1/teacher/question-groups/{groupId}/restore",
            "GET /api/v1/teacher/questions/extract/capabilities",
            "POST /api/v1/teacher/questions/extract",
            "POST /api/v1/teacher/questions/batch",
            // Assessment Question Bank CRUD endpoints (ASM-001, ASM-002, QUESTION_WRITE)
            "POST /api/v1/teacher/questions/images",
            "POST /api/v1/teacher/questions",
            "GET /api/v1/teacher/questions",
            "GET /api/v1/teacher/questions/{questionId}",
            "PUT /api/v1/teacher/questions/{questionId}",
            "PATCH /api/v1/teacher/questions/{questionId}/archive",
            "PATCH /api/v1/teacher/questions/{questionId}/restore",
            // Assessment Homework & Exam Configuration endpoints (ASM-003, ASM-004, EXAM_DRAFT)
            "POST /api/v1/teacher/assessments/homeworks",
            "POST /api/v1/teacher/assessments/exams",
            "GET /api/v1/teacher/assessments",
            "GET /api/v1/teacher/assessments/{assessmentId}",
            "PUT /api/v1/teacher/assessments/{assessmentId}",
            "PATCH /api/v1/teacher/assessments/{assessmentId}/archive",
            // Assessment Question Assembly & Review State Machine (ASM-005, ASM-006, ASM-007)
            "GET /api/v1/teacher/assessments/{assessmentId}/questions",
            "POST /api/v1/teacher/assessments/{assessmentId}/questions",
            "POST /api/v1/teacher/assessments/{assessmentId}/questions/batch",
            "POST /api/v1/teacher/assessments/{assessmentId}/questions/from-group/{groupId}",
            "PUT /api/v1/teacher/assessments/{assessmentId}/questions/{examQuestionId}",
            "DELETE /api/v1/teacher/assessments/{assessmentId}/questions/{examQuestionId}",
            "PUT /api/v1/teacher/assessments/{assessmentId}/questions/reorder",
            "POST /api/v1/teacher/assessments/{assessmentId}/submit-review",
            "POST /api/v1/teacher/assessments/{assessmentId}/publish",
            "POST /api/v1/teacher/assessments/{assessmentId}/reject",
            "POST /api/v1/teacher/assessments/{assessmentId}/release-results",
            // Manual Grading Queue & Essay Grading endpoints (GRD-001, GRD-002, GRD-003, ESSAY_GRADE)
            "GET /api/v1/teacher/grading/queue",
            "GET /api/v1/teacher/grading/attempts/{attemptId}",
            "PUT /api/v1/teacher/grading/attempts/{attemptId}/questions/{examQuestionId}",
            "POST /api/v1/teacher/grading/attempts/{attemptId}/grade-essays",
            // Score Adjustment with audit reason (GRD-004, BR-12, ESSAY_GRADE)
            "PUT /api/v1/teacher/grading/attempts/{attemptId}/questions/{examQuestionId}/adjust",
            // Teacher Grading Reports (GRD-006, REPORTS_VIEW)
            "GET /api/v1/teacher/grading/reports/exams/{examId}/summary",
            "GET /api/v1/teacher/grading/reports/exams/{examId}/questions-analytics",
            "GET /api/v1/teacher/grading/reports/exams/{examId}/students",
            "GET /api/v1/teacher/grading/reports/exams/{examId}/students/{studentId}/attempts",
            // Content Review Inbox & History endpoints (REV-001, REV-002, REV-003)
            "GET /api/v1/teacher/reviews/inbox",
            "GET /api/v1/teacher/reviews/pending-count",
            "GET /api/v1/teacher/reviews/history",
            "GET /api/v1/teacher/reviews/entities/{entityType}/{entityId}/history"
    );

    @Test
    @DisplayName("TEN-004 Completeness Guard: EVERY /api/v1/teacher/** endpoint in Spring MVC is covered by the Cross-Tenant Matrix")
    void allTeacherSpaceEndpointsAreCoveredInMatrix() {
        Set<String> discovered = new TreeSet<>();
        handlerMapping.getHandlerMethods().forEach((mappingInfo, handlerMethod) -> {
            Set<String> patterns = mappingInfo.getPatternValues();
            Set<RequestMethod> methods = mappingInfo.getMethodsCondition().getMethods();
            for (String pattern : patterns) {
                if (pattern.startsWith("/api/v1/teacher/")) {
                    for (RequestMethod method : methods) {
                        discovered.add(method.name() + " " + pattern);
                    }
                }
            }
        });

        assertThat(discovered)
                .as("Every /api/v1/teacher/** endpoint MUST be explicitly covered in CrossTenantMatrixIntegrationTest")
                .containsExactlyInAnyOrderElementsOf(REGISTERED_TEACHER_ENDPOINTS);
    }

    static Stream<Arguments> crossTenantTargetEndpoints() {
        return Stream.of(
                // Direct-ID cross-tenant attacks targeting Tenant A's staffUserId
                Arguments.of("PATCH", "/api/v1/teacher/staff/{staffUserId}/disable", null),
                Arguments.of("PATCH", "/api/v1/teacher/staff/{staffUserId}/enable", null),
                Arguments.of("GET", "/api/v1/teacher/staff/{staffUserId}/permissions", null),
                Arguments.of("POST", "/api/v1/teacher/staff/{staffUserId}/permissions/grant", "{\"permissions\":[\"CONTENT_WRITE\"]}"),
                Arguments.of("POST", "/api/v1/teacher/staff/{staffUserId}/permissions/revoke", "{\"permissions\":[\"CONTENT_WRITE\"]}"),
                Arguments.of("PUT", "/api/v1/teacher/staff/{staffUserId}/permissions", "{\"permissions\":[]}"),
                Arguments.of("PUT", "/api/v1/teacher/staff/{staffUserId}/permissions/bundle/CONTENT", null),
                // Direct-ID cross-tenant attacks targeting Tenant A's teacherId
                Arguments.of("GET", "/api/v1/teacher/spaces/{teacherId}/profile", null),
                Arguments.of("GET", "/api/v1/teacher/spaces/{teacherId}/access-check/CONTENT_WRITE", null),
                Arguments.of("GET", "/api/v1/teacher/spaces/{teacherId}/access-check/VIDEO_UPLOAD", null),
                Arguments.of("GET", "/api/v1/teacher/spaces/{teacherId}/access-check/QUESTION_WRITE", null),
                Arguments.of("GET", "/api/v1/teacher/spaces/{teacherId}/access-check/EXAM_DRAFT", null),
                Arguments.of("GET", "/api/v1/teacher/spaces/{teacherId}/access-check/ESSAY_GRADE", null),
                Arguments.of("GET", "/api/v1/teacher/spaces/{teacherId}/access-check/STUDENTS_VIEW", null),
                Arguments.of("GET", "/api/v1/teacher/spaces/{teacherId}/access-check/REPORTS_VIEW", null),
                // Direct-ID cross-tenant attacks targeting Tenant A's course & section (CAT-001, CAT-002, CAT-006)
                Arguments.of("GET", "/api/v1/teacher/courses/{courseId}", null),
                Arguments.of("PUT", "/api/v1/teacher/courses/{courseId}", "{\"title\":\"Hacked Course\"}"),
                Arguments.of("POST", "/api/v1/teacher/courses/{courseId}/submit", null),
                Arguments.of("POST", "/api/v1/teacher/courses/{courseId}/approve", null),
                Arguments.of("POST", "/api/v1/teacher/courses/{courseId}/reject", "{\"note\":\"hacked\"}"),
                Arguments.of("POST", "/api/v1/teacher/courses/{courseId}/publish", null),
                Arguments.of("POST", "/api/v1/teacher/courses/{courseId}/direct-publish", null),
                Arguments.of("PATCH", "/api/v1/teacher/courses/{courseId}/archive", null),
                Arguments.of("PATCH", "/api/v1/teacher/courses/{courseId}/restore", null),
                Arguments.of("GET", "/api/v1/teacher/courses/{courseId}/sections", null),
                Arguments.of("POST", "/api/v1/teacher/courses/{courseId}/sections", "{\"title\":\"Injected Section\"}"),
                Arguments.of("PUT", "/api/v1/teacher/courses/{courseId}/sections/{sectionId}", "{\"title\":\"Hacked Section\"}"),
                Arguments.of("PUT", "/api/v1/teacher/courses/{courseId}/sections/reorder", "{\"sectionIds\":[\"00000000-0000-0000-0000-000000000001\"]}"),
                Arguments.of("PATCH", "/api/v1/teacher/courses/{courseId}/sections/{sectionId}/hide", null),
                Arguments.of("PATCH", "/api/v1/teacher/courses/{courseId}/sections/{sectionId}/unhide", null),
                Arguments.of("POST", "/api/v1/teacher/courses/{courseId}/sections/{sectionId}/move", "{\"targetCourseId\":\"00000000-0000-0000-0000-000000000001\"}"),
                // Direct-ID cross-tenant attacks targeting Tenant A's lessons & attachments (CAT-003, CAT-006)
                Arguments.of("POST", "/api/v1/teacher/courses/{courseId}/sections/{sectionId}/lessons", "{\"title\":\"Injected Lesson\"}"),
                Arguments.of("GET", "/api/v1/teacher/courses/{courseId}/lessons", null),
                Arguments.of("GET", "/api/v1/teacher/courses/{courseId}/lessons/{lessonId}", null),
                Arguments.of("PUT", "/api/v1/teacher/courses/{courseId}/lessons/{lessonId}", "{\"title\":\"Hacked Lesson\"}"),
                Arguments.of("PUT", "/api/v1/teacher/courses/{courseId}/sections/{sectionId}/lessons/reorder", "{\"lessonIds\":[\"00000000-0000-0000-0000-000000000001\"]}"),
                Arguments.of("POST", "/api/v1/teacher/courses/{courseId}/lessons/{lessonId}/attachments", "{\"fileKey\":\"attachments/x.pdf\",\"fileName\":\"x.pdf\",\"contentType\":\"application/pdf\",\"sizeBytes\":100}"),
                Arguments.of("POST", "/api/v1/teacher/courses/{courseId}/lessons/{lessonId}/attachments/{attachmentId}/ticket", null),
                Arguments.of("GET", "/api/v1/teacher/courses/{courseId}/lessons/{lessonId}/attachments", null),
                Arguments.of("DELETE", "/api/v1/teacher/courses/{courseId}/lessons/{lessonId}/attachments/{attachmentId}", null),
                Arguments.of("POST", "/api/v1/teacher/courses/{courseId}/lessons/{lessonId}/submit", null),
                Arguments.of("POST", "/api/v1/teacher/courses/{courseId}/lessons/{lessonId}/approve", null),
                Arguments.of("POST", "/api/v1/teacher/courses/{courseId}/lessons/{lessonId}/reject", "{\"note\":\"hacked\"}"),
                Arguments.of("POST", "/api/v1/teacher/courses/{courseId}/lessons/{lessonId}/publish", null),
                Arguments.of("POST", "/api/v1/teacher/courses/{courseId}/lessons/{lessonId}/direct-publish", null),
                Arguments.of("DELETE", "/api/v1/teacher/courses/{courseId}/lessons/{lessonId}", null),
                Arguments.of("PATCH", "/api/v1/teacher/courses/{courseId}/lessons/{lessonId}/restore", null),
                // Direct-ID cross-tenant attacks targeting Tenant A's learning paths (CAT-004, CAT-006)
                Arguments.of("GET", "/api/v1/teacher/learning-paths/{id}", null),
                Arguments.of("PUT", "/api/v1/teacher/learning-paths/{id}", "{\"title\":\"Hacked Path\",\"version\":0}"),
                Arguments.of("PUT", "/api/v1/teacher/learning-paths/{id}/courses", "{\"courseIds\":[\"00000000-0000-0000-0000-000000000001\"]}"),
                Arguments.of("PUT", "/api/v1/teacher/learning-paths/{id}/courses/reorder", "{\"orderedCourseIds\":[\"00000000-0000-0000-0000-000000000001\"]}"),
                Arguments.of("POST", "/api/v1/teacher/learning-paths/{id}/courses", "{\"courseId\":\"00000000-0000-0000-0000-000000000001\"}"),
                Arguments.of("DELETE", "/api/v1/teacher/learning-paths/{id}/courses/{courseId}", null),
                Arguments.of("POST", "/api/v1/teacher/learning-paths/{id}/submit", null),
                Arguments.of("POST", "/api/v1/teacher/learning-paths/{id}/approve", null),
                Arguments.of("POST", "/api/v1/teacher/learning-paths/{id}/reject", "{\"note\":\"hacked\"}"),
                Arguments.of("PATCH", "/api/v1/teacher/learning-paths/{id}/publish", null),
                Arguments.of("POST", "/api/v1/teacher/learning-paths/{id}/direct-publish", null),
                Arguments.of("PATCH", "/api/v1/teacher/learning-paths/{id}/archive", null),
                Arguments.of("PATCH", "/api/v1/teacher/learning-paths/{id}/restore", null),
                // Direct-ID cross-tenant attacks targeting Tenant A's video assets (MED-003)
                Arguments.of("GET", "/api/v1/teacher/videos/{assetId}", null),
                Arguments.of("POST", "/api/v1/teacher/videos/{assetId}/retry-upload", null),
                Arguments.of("POST", "/api/v1/teacher/videos/{assetId}/cancel-upload", null),
                Arguments.of("POST", "/api/v1/teacher/videos/{assetId}/preview-playback", null),
                // Direct-ID cross-tenant attacks targeting Tenant A's course enrollments (ENR-001, ENR-005, TEN-003)
                Arguments.of("GET", "/api/v1/teacher/enrollments?courseId={courseId}", null),
                Arguments.of("GET", "/api/v1/teacher/courses/{courseId}/enrollments", null),
                Arguments.of("POST", "/api/v1/teacher/courses/{courseId}/enrollments/manual", "{\"studentId\":\"00000000-0000-0000-0000-000000000001\",\"reason\":\"Cross tenant probe\"}"),
                Arguments.of("PATCH", "/api/v1/teacher/courses/{courseId}/enrollments/students/{studentId}/suspend", "{\"reason\":\"Cross tenant probe\"}"),
                Arguments.of("PATCH", "/api/v1/teacher/courses/{courseId}/enrollments/students/{studentId}/reactivate", "{\"reason\":\"Cross tenant probe\"}"),
                Arguments.of("PATCH", "/api/v1/teacher/courses/{courseId}/enrollments/students/{studentId}/revoke", "{\"reason\":\"Cross tenant probe\"}"),
                Arguments.of("PATCH", "/api/v1/teacher/courses/{courseId}/enrollments/students/{studentId}/expiration", "{\"expiresAt\":null,\"reason\":\"Cross tenant probe\"}"),
                // Direct-ID cross-tenant attacks targeting Tenant A's activation code batches & printable export (ENR-002, ENR-004)
                Arguments.of("POST", "/api/v1/teacher/activation-batches", "{\"courseId\":\"{courseId}\",\"quantity\":5}"),
                Arguments.of("GET", "/api/v1/teacher/activation-batches?courseId={courseId}", null),
                Arguments.of("GET", "/api/v1/teacher/activation-batches/{batchId}", null),
                Arguments.of("POST", "/api/v1/teacher/activation-batches/{batchId}/export?format=PDF", null),
                Arguments.of("POST", "/api/v1/teacher/activation-batches/export?format=CSV", "{\"courseId\":\"{courseId}\",\"quantity\":5}"),
                // Direct-ID cross-tenant attacks targeting Tenant A's Question Groups & Question Bank items (ASM-002, Wave 06 ISS-06)
                Arguments.of("GET", "/api/v1/teacher/question-groups/{groupId}", null),
                Arguments.of("PUT", "/api/v1/teacher/question-groups/{groupId}", "{\"name\":\"Hacked Group\",\"defaultType\":\"ESSAY\",\"defaultDifficulty\":\"HARD\",\"defaultMarks\":5.00}"),
                Arguments.of("PATCH", "/api/v1/teacher/question-groups/{groupId}/archive", null),
                Arguments.of("PATCH", "/api/v1/teacher/question-groups/{groupId}/restore", null),
                Arguments.of("GET", "/api/v1/teacher/questions?groupId={groupId}", null),
                Arguments.of("POST", "/api/v1/teacher/questions", "{\"type\":\"ESSAY\",\"prompt\":\"Injected into foreign group\",\"marks\":2.00,\"groupId\":\"{groupId}\",\"options\":[]}"),
                Arguments.of("POST", "/api/v1/teacher/questions/batch", "{\"existingGroupId\":\"{groupId}\",\"items\":[{\"type\":\"ESSAY\",\"prompt\":\"Batch injected into foreign group\",\"marks\":2.00,\"options\":[]}]}"),
                Arguments.of("GET", "/api/v1/teacher/questions/{questionId}", null),
                Arguments.of("PUT", "/api/v1/teacher/questions/{questionId}", "{\"type\":\"ESSAY\",\"prompt\":\"Hacked question\",\"marks\":5.00,\"options\":[]}"),
                Arguments.of("PATCH", "/api/v1/teacher/questions/{questionId}/archive", null),
                Arguments.of("PATCH", "/api/v1/teacher/questions/{questionId}/restore", null),
                // Direct-ID cross-tenant attacks targeting Tenant A's Homeworks & Exams (ASM-003, ASM-004)
                Arguments.of("POST", "/api/v1/teacher/assessments/homeworks", "{\"courseId\":\"{courseId}\",\"lessonId\":\"{lessonId}\",\"title\":\"Injected HW\"}"),
                Arguments.of("POST", "/api/v1/teacher/assessments/exams", "{\"courseId\":\"{courseId}\",\"title\":\"Injected Exam\",\"startsAt\":\"2027-01-01T10:00:00Z\",\"endsAt\":\"2027-01-01T12:00:00Z\",\"durationMin\":60}"),
                Arguments.of("GET", "/api/v1/teacher/assessments?courseId={courseId}", null),
                Arguments.of("GET", "/api/v1/teacher/assessments/{assessmentId}", null),
                Arguments.of("PUT", "/api/v1/teacher/assessments/{assessmentId}", "{\"title\":\"Hacked HW\"}"),
                Arguments.of("PATCH", "/api/v1/teacher/assessments/{assessmentId}/archive", null),
                // Direct-ID cross-tenant attacks targeting Question Assembly & Review (ASM-005, ASM-006, ASM-007, Wave 06 ISS-06)
                Arguments.of("GET", "/api/v1/teacher/assessments/{assessmentId}/questions", null),
                Arguments.of("POST", "/api/v1/teacher/assessments/{assessmentId}/questions", "{\"questionId\":\"{questionId}\"}"),
                Arguments.of("POST", "/api/v1/teacher/assessments/{assessmentId}/questions/batch", "{\"questions\":[{\"questionId\":\"{questionId}\"}]}"),
                Arguments.of("POST", "/api/v1/teacher/assessments/{assessmentId}/questions/from-group/{groupId}", null),
                Arguments.of("PUT", "/api/v1/teacher/assessments/{assessmentId}/questions/{examQuestionId}", "{\"marks\":10.0}"),
                Arguments.of("DELETE", "/api/v1/teacher/assessments/{assessmentId}/questions/{examQuestionId}", null),
                Arguments.of("PUT", "/api/v1/teacher/assessments/{assessmentId}/questions/reorder", "{\"questionIds\":[{examQuestionId}]}"),
                Arguments.of("POST", "/api/v1/teacher/assessments/{assessmentId}/submit-review", "{\"note\":\"Hacked review\"}"),
                Arguments.of("POST", "/api/v1/teacher/assessments/{assessmentId}/publish", null),
                Arguments.of("POST", "/api/v1/teacher/assessments/{assessmentId}/reject", "{\"reviewNote\":\"Hacked rejection\"}"),
                Arguments.of("POST", "/api/v1/teacher/assessments/{assessmentId}/release-results", null),
                // Direct-ID cross-tenant attacks targeting Manual Grading endpoints (GRD-001, GRD-002, GRD-003)
                Arguments.of("GET", "/api/v1/teacher/grading/queue?courseId={courseId}", null),
                Arguments.of("GET", "/api/v1/teacher/grading/queue?examId={assessmentId}", null),
                Arguments.of("GET", "/api/v1/teacher/grading/attempts/{attemptId}", null),
                Arguments.of("PUT", "/api/v1/teacher/grading/attempts/{attemptId}/questions/{examQuestionId}", "{\"score\":4.00,\"feedback\":\"Hacked\"}"),
                Arguments.of("POST", "/api/v1/teacher/grading/attempts/{attemptId}/grade-essays", "{\"items\":[{\"examQuestionId\":{examQuestionId},\"score\":4.00,\"feedback\":\"Hacked\"}]}"),
                // Score Adjustment with audit reason (GRD-004, BR-12)
                Arguments.of("PUT", "/api/v1/teacher/grading/attempts/{attemptId}/questions/{examQuestionId}/adjust", "{\"newScore\":4.00,\"reason\":\"Authorized re-evaluation after review\"}"),
                // Teacher Grading Reports (GRD-006, REPORTS_VIEW)
                Arguments.of("GET", "/api/v1/teacher/grading/reports/exams/{examId}/summary", null),
                Arguments.of("GET", "/api/v1/teacher/grading/reports/exams/{examId}/questions-analytics", null),
                Arguments.of("GET", "/api/v1/teacher/grading/reports/exams/{examId}/students", null),
                Arguments.of("GET", "/api/v1/teacher/grading/reports/exams/{examId}/students/{studentId}/attempts", null),
                // Content Review History direct-ID cross-tenant attacks (REV-003)
                Arguments.of("GET", "/api/v1/teacher/reviews/history?entityType=COURSE&entityId={courseId}", null),
                Arguments.of("GET", "/api/v1/teacher/reviews/entities/COURSE/{courseId}/history", null)
        );
    }

    @ParameterizedTest(name = "Cross-Tenant Matrix: {0} {1}")
    @MethodSource("crossTenantTargetEndpoints")
    @DisplayName("TEN-004: Teacher B, Moderator B (FULL), Student, and Support CANNOT access/mutate ANY Tenant A resource")
    void crossTenantActorsCannotTouchTenantAResources(String method, String pathTemplate, String jsonBody) throws Exception {
        String resolvedPath = pathTemplate
                .replace("{teacherId}", teacherAId.toString())
                .replace("{staffUserId}", moderatorAId.toString())
                .replace("{courseId}", teacherACourseId.toString())
                .replace("{sectionId}", teacherASectionId.toString())
                .replace("{lessonId}", teacherALessonId != null ? teacherALessonId.toString() : "")
                .replace("{attachmentId}", teacherALessonAttachmentId != null ? teacherALessonAttachmentId.toString() : "")
                .replace("{id}", teacherALearningPathId.toString())
                .replace("{assetId}", teacherAVideoAssetId != null ? teacherAVideoAssetId.toString() : "")
                .replace("{batchId}", teacherAActivationBatchId != null ? teacherAActivationBatchId.toString() : "")
                .replace("{groupId}", teacherAQuestionGroupId != null ? teacherAQuestionGroupId.toString() : "")
                .replace("{questionId}", teacherAQuestionId != null ? teacherAQuestionId.toString() : "")
                .replace("{assessmentId}", teacherAAssessmentId != null ? teacherAAssessmentId.toString() : "")
                .replace("{examId}", teacherAAssessmentId != null ? teacherAAssessmentId.toString() : "")
                .replace("{examQuestionId}", teacherAExamQuestionId != null ? teacherAExamQuestionId.toString() : "1")
                .replace("{attemptId}", UUID.randomUUID().toString())
                .replace("{studentId}", UUID.randomUUID().toString());
        String resolvedBody = jsonBody != null
                ? jsonBody.replace("{courseId}", teacherACourseId.toString())
                        .replace("{lessonId}", teacherALessonId != null ? teacherALessonId.toString() : "")
                        .replace("{groupId}", teacherAQuestionGroupId != null ? teacherAQuestionGroupId.toString() : "")
                        .replace("{questionId}", teacherAQuestionId != null ? teacherAQuestionId.toString() : "")
                        .replace("{examQuestionId}", teacherAExamQuestionId != null ? teacherAExamQuestionId.toString() : "1")
                : null;

        for (String attackerToken : new String[]{teacherBToken, moderatorBToken, studentToken, supportToken}) {
            var reqBuilder = request(HttpMethod.valueOf(method), resolvedPath)
                    .header("Authorization", "Bearer " + attackerToken)
                    // Attempt header + query spoofing of Tenant A
                    .header("X-Teacher-Id", teacherAId.toString())
                    .queryParam("teacherId", teacherAId.toString());

            if (resolvedBody != null) {
                reqBuilder.contentType(MediaType.APPLICATION_JSON).content(resolvedBody);
            }

            MvcResult result = mockMvc.perform(reqBuilder).andReturn();
            int status = result.getResponse().getStatus();
            String body = result.getResponse().getContentAsString();

            assertThat(status)
                    .as("Attacker calling %s %s must be denied with 403 or 404", method, resolvedPath)
                    .isIn(403, 404);
            var json = objectMapper.readTree(body);
            assertThat(json.has("data") && !json.get("data").isNull())
                    .as("Denied cross-tenant response must NEVER contain a data payload")
                    .isFalse();
            assertThat(json.path("message").asText())
                    .as("Error message must NEVER leak Tenant A identifiers or secret data")
                    .doesNotContain(TENANT_A_SECRET_NAME)
                    .doesNotContain(TENANT_A_SLUG)
                    .doesNotContain(teacherAId.toString())
                    .doesNotContain(moderatorAId.toString());
            assertThat(body)
                    .as("Response body must NEVER leak Tenant A secret fields")
                    .doesNotContain(TENANT_A_SECRET_NAME)
                    .doesNotContain(TENANT_A_SLUG);
        }
    }

    @Test
    @DisplayName("TEN-004: Self-scoped endpoints strictly resolve server-side effectiveTeacherId, ignore spoofed headers, and clear ThreadLocal")
    void selfScopedEndpoints_ignoreSpoofedTenantHeadersAndClearContext() throws Exception {
        // Teacher B with spoofed X-Teacher-Id=teacherA still gets strictly Teacher B's own profile & staff
        MvcResult profileRes = mockMvc.perform(get("/api/v1/teacher/profile")
                        .header("Authorization", "Bearer " + teacherBToken)
                        .header("X-Teacher-Id", teacherAId.toString())
                        .queryParam("teacherId", teacherAId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.userId").value(teacherBId.toString()))
                .andExpect(jsonPath("$.data.slug").value("tenant-beta"))
                .andReturn();
        assertThat(profileRes.getResponse().getContentAsString()).doesNotContain(TENANT_A_SECRET_NAME);

        // Teacher B's staff list contains ONLY Moderator B, never Moderator A
        MvcResult staffRes = mockMvc.perform(get("/api/v1/teacher/staff")
                        .header("Authorization", "Bearer " + teacherBToken)
                        .header("X-Teacher-Id", teacherAId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].staffUserId").value(moderatorBId.toString()))
                .andReturn();
        assertThat(staffRes.getResponse().getContentAsString()).doesNotContain(moderatorAId.toString());

        // Moderator B resolving /api/v1/teacher/scope with spoofed X-Teacher-Id=teacherA resolves strictly to Teacher B
        mockMvc.perform(get("/api/v1/teacher/scope")
                        .header("Authorization", "Bearer " + moderatorBToken)
                        .header("X-Teacher-Id", teacherAId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.effectiveTeacherId").value(teacherBId.toString()))
                .andExpect(jsonPath("$.data.actorUserId").value(moderatorBId.toString()))
                .andExpect(jsonPath("$.data.owner").value(false));

        // Positive sanity check: Moderator A CAN access Teacher A's own space profile
        mockMvc.perform(get("/api/v1/teacher/spaces/" + teacherAId + "/profile")
                        .header("Authorization", "Bearer " + moderatorAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.userId").value(teacherAId.toString()))
                .andExpect(jsonPath("$.data.slug").value(TENANT_A_SLUG));

        // Moderator A CANNOT invoke owner-only mutation endpoints even in own space
        mockMvc.perform(put("/api/v1/teacher/profile")
                        .header("Authorization", "Bearer " + moderatorAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateTeacherProfileRequest("Hacked", "Sub", "Bio"))))
                .andExpect(status().isForbidden());

        // Teacher B resolving /api/v1/teacher/reviews/inbox with spoofed X-Teacher-Id=teacherA gets strictly Teacher B's inbox
        mockMvc.perform(get("/api/v1/teacher/reviews/inbox")
                        .header("Authorization", "Bearer " + teacherBToken)
                        .header("X-Teacher-Id", teacherAId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isArray());

        // Teacher B resolving /api/v1/teacher/reviews/pending-count gets strictly Teacher B's count
        mockMvc.perform(get("/api/v1/teacher/reviews/pending-count")
                        .header("Authorization", "Bearer " + teacherBToken)
                        .header("X-Teacher-Id", teacherAId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pendingCount").isNumber());

        // Teacher B resolving /api/v1/teacher/dashboard (TEN-008) with spoofed X-Teacher-Id=teacherA gets strictly Teacher B's workspace
        MvcResult dashRes = mockMvc.perform(get("/api/v1/teacher/dashboard")
                        .header("Authorization", "Bearer " + teacherBToken)
                        .header("X-Teacher-Id", teacherAId.toString())
                        .queryParam("teacherId", teacherAId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.space.teacherId").value(teacherBId.toString()))
                .andReturn();
        assertThat(dashRes.getResponse().getContentAsString())
                .doesNotContain(TENANT_A_SECRET_NAME)
                .doesNotContain(TENANT_A_SLUG)
                .doesNotContain("Tenant A Physics Course");

        // TenantContext ThreadLocal is ALWAYS cleared after HTTP filter completes
        assertThat(TenantContext.getTenantId()).isNull();

        // PostgreSQL transaction-local tenant context binds inside TX and clears cleanly on commit
        String insideTx = transactionTemplate.execute(status -> {
            tenantDbSessionHelper.bindTransactionTenant(teacherAId);
            return tenantDbSessionHelper.currentTransactionTenant();
        });
        assertThat(insideTx).isEqualTo(teacherAId.toString());

        String outsideTx = transactionTemplate.execute(status -> tenantDbSessionHelper.currentTransactionTenant());
        assertThat(outsideTx).isNullOrEmpty();
    }

    @Test
    @DisplayName("TEN-009 & QA-004: Student cross-tenant media/download/progress isolation and zero cache-key or thread-context collisions")
    void studentMediaDownloadAndCacheKeys_isolatedAcrossTenantsWithoutCollision() throws Exception {
        // 1. Unenrolled/other-tenant student cannot access Tenant A's draft/protected lessons, attachments, progress, or assessments
        String[] studentCrossTenantProbes = {
                "POST /api/v1/student/courses/" + teacherACourseId + "/lessons/" + teacherALessonId + "/playback",
                "POST /api/v1/student/courses/" + teacherACourseId + "/lessons/" + teacherALessonId + "/heartbeat",
                "POST /api/v1/student/courses/" + teacherACourseId + "/lessons/" + teacherALessonId + "/attachments/" + teacherALessonAttachmentId + "/ticket",
                "GET /api/v1/student/courses/" + teacherACourseId + "/progress",
                "GET /api/v1/student/courses/" + teacherACourseId + "/assessments",
                "GET /api/v1/student/courses/" + teacherACourseId + "/assessments/" + teacherAAssessmentId
        };

        for (String probe : studentCrossTenantProbes) {
            String[] parts = probe.split(" ", 2);
            var req = request(HttpMethod.valueOf(parts[0]), parts[1])
                    .header("Authorization", "Bearer " + studentToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"positionSec\":10,\"deltaSec\":10,\"startSession\":true}");
            MvcResult res = mockMvc.perform(req).andReturn();
            assertThat(res.getResponse().getStatus())
                    .as("Student cross-tenant probe %s must be rejected with 403 or 404", probe)
                    .isIn(403, 404);
            assertThat(res.getResponse().getContentAsString())
                    .doesNotContain(TENANT_A_SECRET_NAME)
                    .doesNotContain("Tenant A Physics Course");
        }

        // 2. Cache / Session Registry Key Collision Guard (QA-004 Step 2):
        // Composite keys (studentId:courseId) must strictly isolate Tenant A courses from Tenant B courses and Student 1 from Student 2
        UUID student1 = UUID.randomUUID();
        UUID student2 = UUID.randomUUID();
        UUID tenantACourse = UUID.randomUUID();
        UUID tenantBCourse = UUID.randomUUID();
        Instant issuedAt = Instant.now().minusSeconds(30);
        Instant expiresAt = Instant.now().plusSeconds(1800);

        activeMediaSessionRegistry.registerActivePlaybackSession(student1, tenantACourse, "vid-A", expiresAt);
        activeMediaSessionRegistry.registerActivePlaybackSession(student1, tenantBCourse, "vid-B", expiresAt);
        activeMediaSessionRegistry.registerActivePlaybackSession(student2, tenantACourse, "vid-A", expiresAt);

        Set<String> revokedVideos = activeMediaSessionRegistry.revokeCourseAccess(student1, tenantACourse, Instant.now());
        assertThat(revokedVideos).containsExactly("vid-A");

        assertThat(activeMediaSessionRegistry.isIssuedBeforeRevocation(student1, tenantACourse, issuedAt))
                .as("Revoked (student1, tenantACourse) must block pre-revocation tokens")
                .isTrue();
        assertThat(activeMediaSessionRegistry.isIssuedBeforeRevocation(student1, tenantBCourse, issuedAt))
                .as("Tenant B course for same student must NEVER suffer cache-key collision")
                .isFalse();
        assertThat(activeMediaSessionRegistry.isIssuedBeforeRevocation(student2, tenantACourse, issuedAt))
                .as("Student 2 in same Tenant A course must NEVER suffer cache-key collision")
                .isFalse();

        // 3. Concurrent Thread & PostgreSQL Transaction Tenant Context Isolation
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<String> txA = pool.submit(() -> transactionTemplate.execute(s -> {
                TenantContext.setTenantId(teacherAId);
                try {
                    tenantDbSessionHelper.bindTransactionTenant(teacherAId);
                    return TenantContext.getTenantId() + "|" + tenantDbSessionHelper.currentTransactionTenant();
                } finally {
                    TenantContext.clear();
                }
            }));
            Future<String> txB = pool.submit(() -> transactionTemplate.execute(s -> {
                TenantContext.setTenantId(teacherBId);
                try {
                    tenantDbSessionHelper.bindTransactionTenant(teacherBId);
                    return TenantContext.getTenantId() + "|" + tenantDbSessionHelper.currentTransactionTenant();
                } finally {
                    TenantContext.clear();
                }
            }));

            assertThat(txA.get(10, TimeUnit.SECONDS)).isEqualTo(teacherAId + "|" + teacherAId);
            assertThat(txB.get(10, TimeUnit.SECONDS)).isEqualTo(teacherBId + "|" + teacherBId);
        } finally {
            pool.shutdownNow();
        }
    }

    private String loginAndGetToken(String phone, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(phone, password))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString())
                .at("/data/accessToken/accessToken").asText();
    }
}
