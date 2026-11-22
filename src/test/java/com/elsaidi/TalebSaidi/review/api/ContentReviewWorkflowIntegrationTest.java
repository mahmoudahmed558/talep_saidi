package com.elsaidi.TalebSaidi.review.api;

import com.elsaidi.TalebSaidi.catalog.api.ContentWorkflowActionRequest;
import com.elsaidi.TalebSaidi.catalog.api.CreateCourseRequest;
import com.elsaidi.TalebSaidi.catalog.api.CreateLessonRequest;
import com.elsaidi.TalebSaidi.catalog.api.CreateSectionRequest;
import com.elsaidi.TalebSaidi.catalog.api.UpdateCourseRequest;
import com.elsaidi.TalebSaidi.catalog.domain.CourseGradeLevel;
import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.common.security.StaffPermission;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.identity.api.UserAccountView;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.teacherspace.api.AddStaffRequest;
import com.elsaidi.TalebSaidi.teacherspace.api.CreateTeacherSpaceRequest;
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
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end integration test suite verifying:
 * <ul>
 *   <li><strong>REV-001:</strong> Content Review State Machine (DRAFT -> PENDING_REVIEW -> APPROVED -> PUBLISHED,
 *       Role-action matrix, Moderator cannot publish DoD).</li>
 *   <li><strong>REV-002:</strong> Teacher Review Inbox (Tenant-scoped pending query, entityType filter, badge counting, pagination).</li>
 *   <li><strong>REV-003:</strong> Mandatory Rejection Reason, Assistant History Inspection, Resubmission & Append-Only History, Anti-IDOR.</li>
 * </ul>
 */
@SpringBootTest
@EnabledIf("isPostgres18Available")
public class ContentReviewWorkflowIntegrationTest {

    private static Postgres18TestServer postgres;

    @Autowired private WebApplicationContext webApplicationContext;
    @Autowired private UserLifecycleService userLifecycleService;
    @Autowired private PasswordHashService passwordHashService;
    @Autowired private RateLimitStore rateLimitStore;

    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper();

    private static boolean seeded = false;
    private static UUID teacherAId;
    private static String teacherAToken;
    private static UUID modAId;
    private static String modAToken;
    private static UUID teacherBId;
    private static String teacherBToken;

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
    void setUp() throws Exception {
        mockMvc = MockMvcBuilders
                .webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();

        rateLimitStore.resetLocalCounters();

        if (!seeded) {
            String pass = "StrongP@ssw0rd!123";
            String hash = passwordHashService.hash(pass);
            String runId = String.valueOf(System.currentTimeMillis()).substring(7);

            // 1. Create Super Admin to provision spaces
            UserAccountView adm = userLifecycleService.createAccount("010" + runId + "01", "rev-adm-" + runId + "@test.com", hash, "مدير المنصة", UserRole.SUPER_ADMIN, true);
            String adminToken = loginAndGetToken("010" + runId + "01", pass);

            // 2. Teacher A + Space
            UserAccountView tA = userLifecycleService.createAccount("010" + runId + "02", "rev-ta-" + runId + "@test.com", hash, "أستاذ الأحياء أ", UserRole.TEACHER, true);
            teacherAId = tA.id();
            teacherAToken = loginAndGetToken("010" + runId + "02", pass);

            mockMvc.perform(post("/api/v1/admin/teachers")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                    teacherAId, "أستاذ الأحياء", "bio-rev-" + runId, "أحياء", "نبذة", 5000, 10))))
                    .andExpect(status().isCreated());

            // 3. Moderator A with CONTENT_WRITE permission
            UserAccountView mA = userLifecycleService.createAccount("010" + runId + "03", "rev-ma-" + runId + "@test.com", hash, "مساعد محتوى أ", UserRole.MODERATOR, true);
            modAId = mA.id();
            modAToken = loginAndGetToken("010" + runId + "03", pass);

            mockMvc.perform(post("/api/v1/teacher/staff")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new AddStaffRequest(modAId))))
                    .andExpect(status().isCreated());

            mockMvc.perform(put("/api/v1/teacher/staff/" + modAId + "/permissions/bundle/CONTENT")
                            .header("Authorization", "Bearer " + teacherAToken))
                    .andExpect(status().isOk());

            // 4. Teacher B + Space (Tenant B)
            UserAccountView tB = userLifecycleService.createAccount("010" + runId + "04", "rev-tb-" + runId + "@test.com", hash, "أستاذ الكيمياء ب", UserRole.TEACHER, true);
            teacherBId = tB.id();
            teacherBToken = loginAndGetToken("010" + runId + "04", pass);

            mockMvc.perform(post("/api/v1/admin/teachers")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                    teacherBId, "أستاذ الكيمياء", "chem-rev-" + runId, "كيمياء", "نبذة", 5000, 10))))
                    .andExpect(status().isCreated());

            seeded = true;
        }
    }

    // =========================================================================
    // REV-001 Tests: Content Review State Machine & Role DoD
    // =========================================================================

    @Test
    @DisplayName("REV-001: Assistant can create DRAFT and submit for review, but CANNOT approve or publish (DoD)")
    void contentReview_assistantCannotApproveOrPublish() throws Exception {
        String slug = "course-rev1-" + System.currentTimeMillis();

        // 1. Assistant creates course draft
        MvcResult createRes = mockMvc.perform(post("/api/v1/teacher/courses")
                        .header("Authorization", "Bearer " + modAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateCourseRequest(
                                "كورس البيولوجيا للثانوية", slug, "شرح تفصيلي",
                                CourseGradeLevel.SEC_3, "covers/bio.jpg", 15000, "EGP"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andReturn();

        UUID courseId = UUID.fromString(objectMapper.readTree(createRes.getResponse().getContentAsString()).at("/data/id").asText());

        // 2. Assistant submits for review -> PENDING_REVIEW
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/submit")
                        .header("Authorization", "Bearer " + modAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ContentWorkflowActionRequest("أرجو مراجعة الكورس يا مستر"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING_REVIEW"));

        // 3. Assistant attempts to APPROVE -> 403 Forbidden
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/approve")
                        .header("Authorization", "Bearer " + modAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ContentWorkflowActionRequest("موافقة"))))
                .andExpect(status().isForbidden());

        // 4. Assistant attempts to PUBLISH -> 403 Forbidden
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/publish")
                        .header("Authorization", "Bearer " + modAToken))
                .andExpect(status().isForbidden());

        // 5. Teacher owner APPROVES successfully -> APPROVED
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/approve")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ContentWorkflowActionRequest("معتمد"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("APPROVED"));

        // 6. Teacher owner PUBLISHES successfully -> PUBLISHED
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/publish")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PUBLISHED"));
    }

    // =========================================================================
    // REV-002 Tests: Teacher Review Inbox & Isolation
    // =========================================================================

    @Test
    @DisplayName("REV-002: Teacher Review Inbox displays pending items with entityType filter, pagination, and multi-tenant isolation")
    void teacherReviewInbox_queryAndIsolation() throws Exception {
        String runSuffix = String.valueOf(System.currentTimeMillis()).substring(8);
        String courseSlug = "inbox-crs-" + runSuffix;

        // 1. Create a course and submit for review
        MvcResult cRes = mockMvc.perform(post("/api/v1/teacher/courses")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateCourseRequest(
                                "كورس المراجعة الشاملة", courseSlug, "وصف",
                                CourseGradeLevel.SEC_1, "covers/c1.jpg", 5000, "EGP"))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID courseId = UUID.fromString(objectMapper.readTree(cRes.getResponse().getContentAsString()).at("/data/id").asText());

        // Add section and lesson
        MvcResult secRes = mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/sections")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateSectionRequest("الفصل الأول", 0))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID sectionId = UUID.fromString(objectMapper.readTree(secRes.getResponse().getContentAsString()).at("/data/id").asText());

        MvcResult lRes = mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/sections/" + sectionId + "/lessons")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateLessonRequest("الدرس الأول التجريبي", "وصف", 0, false, 5, null))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID lessonId = UUID.fromString(objectMapper.readTree(lRes.getResponse().getContentAsString()).at("/data/id").asText());

        // Submit course for review
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/submit")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ContentWorkflowActionRequest("مطلوب مراجعة الكورس"))))
                .andExpect(status().isOk());

        // Submit lesson for review
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/lessons/" + lessonId + "/submit")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ContentWorkflowActionRequest("مطلوب مراجعة الدرس"))))
                .andExpect(status().isOk());

        // 2. Query Teacher A review inbox
        mockMvc.perform(get("/api/v1/teacher/reviews/inbox")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .param("page", "0")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.items", hasSize(greaterThanOrEqualTo(2))))
                .andExpect(jsonPath("$.data.totalElements", greaterThanOrEqualTo(2)));

        // 3. Filter by entityType=COURSE
        mockMvc.perform(get("/api/v1/teacher/reviews/inbox")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .param("entityType", "COURSE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].entityType").value("COURSE"))
                .andExpect(jsonPath("$.data.items[0].entityId").value(courseId.toString()));

        // 4. Filter by entityType=LESSON -> Parent details populated
        mockMvc.perform(get("/api/v1/teacher/reviews/inbox")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .param("entityType", "LESSON"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].entityType").value("LESSON"))
                .andExpect(jsonPath("$.data.items[0].parentId").value(courseId.toString()))
                .andExpect(jsonPath("$.data.items[0].parentTitle").value("كورس المراجعة الشاملة"));

        // 5. Query pending badge count
        mockMvc.perform(get("/api/v1/teacher/reviews/pending-count")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pendingCount", greaterThanOrEqualTo(2)));

        // 6. Multi-Tenant isolation: Teacher B sees 0 pending items from Teacher A
        mockMvc.perform(get("/api/v1/teacher/reviews/inbox")
                        .header("Authorization", "Bearer " + teacherBToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(0)))
                .andExpect(jsonPath("$.data.totalElements").value(0));

        mockMvc.perform(get("/api/v1/teacher/reviews/pending-count")
                        .header("Authorization", "Bearer " + teacherBToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pendingCount").value(0));
    }

    // =========================================================================
    // REV-003 Tests: Reject Reason, Resubmission & Append-Only History, Anti-IDOR
    // =========================================================================

    @Test
    @DisplayName("REV-003: Rejection requires non-blank reviewNote; history records all events without overwriting; Anti-IDOR")
    void contentReview_rejectionAndImmutableHistory() throws Exception {
        String slug = "course-rej-" + System.currentTimeMillis();

        // 1. Create course and submit
        MvcResult cRes = mockMvc.perform(post("/api/v1/teacher/courses")
                        .header("Authorization", "Bearer " + modAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateCourseRequest(
                                "كورس المراجعة والرفض", slug, "وصف الكورس",
                                CourseGradeLevel.SEC_2, "covers/rej.jpg", 10000, "EGP"))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID courseId = UUID.fromString(objectMapper.readTree(cRes.getResponse().getContentAsString()).at("/data/id").asText());

        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/submit")
                        .header("Authorization", "Bearer " + modAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ContentWorkflowActionRequest("النسخة الأولى يا مستر"))))
                .andExpect(status().isOk());

        // 2. Teacher attempts to REJECT without reviewNote -> 400 Bad Request (CAT-016)
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/reject")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ContentWorkflowActionRequest("   "))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CAT-016"));

        // 3. Teacher rejects with clear review note -> REJECTED
        String rejectReason = "يرجى تعديل وصف الكورس وإضافة رابط مرجعي";
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/reject")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ContentWorkflowActionRequest(rejectReason))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("REJECTED"))
                .andExpect(jsonPath("$.data.reviewNote").value(rejectReason));

        // 4. Assistant inspects review history -> Sees SUBMIT and REJECT
        MvcResult histRes1 = mockMvc.perform(get("/api/v1/teacher/reviews/history")
                        .header("Authorization", "Bearer " + modAToken)
                        .param("entityType", "COURSE")
                        .param("entityId", courseId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data", hasSize(2)))
                .andExpect(jsonPath("$.data[0].action").value("SUBMIT"))
                .andExpect(jsonPath("$.data[0].note").value("النسخة الأولى يا مستر"))
                .andExpect(jsonPath("$.data[1].action").value("REJECT"))
                .andExpect(jsonPath("$.data[1].note").value(rejectReason))
                .andReturn();

        // 5. Assistant corrects the course and RESUBMITS
        mockMvc.perform(put("/api/v1/teacher/courses/" + courseId)
                        .header("Authorization", "Bearer " + modAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateCourseRequest(
                                "كورس المراجعة والرفض - معدل", slug, "وصف معدل تماماً",
                                CourseGradeLevel.SEC_2, "covers/rej.jpg", 10000, "EGP"))))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/submit")
                        .header("Authorization", "Bearer " + modAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ContentWorkflowActionRequest("تم تعديل الوصف وإعادة الإرسال"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING_REVIEW"));

        // 6. Review history now has 3 entries: None deleted, full chronological audit preserved (REV-003)
        mockMvc.perform(get("/api/v1/teacher/reviews/entities/COURSE/" + courseId + "/history")
                        .header("Authorization", "Bearer " + modAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(3)))
                .andExpect(jsonPath("$.data[0].action").value("SUBMIT"))
                .andExpect(jsonPath("$.data[1].action").value("REJECT"))
                .andExpect(jsonPath("$.data[1].note").value(rejectReason))
                .andExpect(jsonPath("$.data[2].action").value("SUBMIT"))
                .andExpect(jsonPath("$.data[2].note").value("تم تعديل الوصف وإعادة الإرسال"));

        // 7. Anti-IDOR: Teacher B cannot inspect history of Teacher A's course -> 404 NOT_FOUND (REV-001)
        mockMvc.perform(get("/api/v1/teacher/reviews/history")
                        .header("Authorization", "Bearer " + teacherBToken)
                        .param("entityType", "COURSE")
                        .param("entityId", courseId.toString()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("REV-001"));
    }

    private String loginAndGetToken(String phone, String password) throws Exception {
        String body = String.format("{\"phone\":\"%s\",\"password\":\"%s\"}", phone, password);
        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/accessToken/accessToken").asText();
    }
}
