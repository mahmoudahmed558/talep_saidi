package com.elsaidi.TalebSaidi.catalog.api;

import com.elsaidi.TalebSaidi.catalog.domain.CourseGradeLevel;
import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.identity.api.LoginRequest;
import com.elsaidi.TalebSaidi.identity.api.UserAccountView;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.media.application.VideoProcessingStatus;
import com.elsaidi.TalebSaidi.media.infrastructure.video.MockVideoProvider;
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
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;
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

/**
 * End-to-end PostgreSQL 18 integration tests covering:
 * <ul>
 *   <li><strong>CAT-003:</strong> Lessons CRUD, explicit {@code freePreview}, attachments, atomic ordering,
 *       soft delete/restore, cross-tenant anti-IDOR video binding, and DoD media readiness gate.</li>
 *   <li><strong>CAT-006:</strong> Strict publishing workflow state machine ({@code DRAFT -> PENDING_REVIEW ->
 *       APPROVED -> PUBLISHED}, {@code REJECTED}, {@code ARCHIVED}), separation of {@code APPROVE} and
 *       {@code PUBLISH}, BR-02 moderator restrictions, and immutable persistence in both {@code content_reviews}
 *       and {@code audit_log}.</li>
 * </ul>
 */
@SpringBootTest
@EnabledIf("isPostgres18Available")
@DisplayName("Catalog Lessons, Resources & Publishing Workflow Integration Tests (CAT-003 + CAT-006)")
class CatalogLessonAndWorkflowApiIntegrationTest {

    private static Postgres18TestServer postgres;

    @Autowired private WebApplicationContext webApplicationContext;
    @Autowired private UserLifecycleService userLifecycleService;
    @Autowired private PasswordHashService passwordHashService;
    @Autowired private RateLimitStore rateLimitStore;
    @Autowired private JdbcClient jdbcClient;
    @Autowired private MockVideoProvider mockVideoProvider;

    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper();

    private static boolean fixtureReady = false;
    private static UUID teacherAId;
    private static UUID staffAId;
    private static UUID teacherBId;
    private static String teacherAToken;
    private static String staffAToken;
    private static String teacherBToken;
    private static UUID courseAId;
    private static UUID sectionAId;
    private static UUID courseBId;
    private static UUID sectionBId;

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
            String pass = "Lesson#Secure2026";
            String hash = passwordHashService.hash(pass);

            userLifecycleService.createAccount("01088991101", "les-admin@test.com", hash, "Admin", UserRole.SUPER_ADMIN, true);
            String adminToken = loginAndGetToken("01088991101", pass);

            UserAccountView ta = userLifecycleService.createAccount("01088991102", "les-ta@test.com", hash, "Teacher A", UserRole.TEACHER, true);
            teacherAId = ta.id();
            teacherAToken = loginAndGetToken("01088991102", pass);

            UserAccountView sa = userLifecycleService.createAccount("01088991103", "les-sa@test.com", hash, "Staff A", UserRole.MODERATOR, true);
            staffAId = sa.id();
            staffAToken = loginAndGetToken("01088991103", pass);

            UserAccountView tb = userLifecycleService.createAccount("01088991104", "les-tb@test.com", hash, "Teacher B", UserRole.TEACHER, true);
            teacherBId = tb.id();
            teacherBToken = loginAndGetToken("01088991104", pass);

            // Provision Teacher Spaces
            mockMvc.perform(post("/api/v1/admin/teachers")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                    teacherAId, "أستاذ فيزياء أ", "les-phys-a", "فيزياء", "نبذة", 5000, 10))))
                    .andExpect(status().isCreated());

            mockMvc.perform(post("/api/v1/admin/teachers")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                    teacherBId, "أستاذ كيمياء ب", "les-chem-b", "كيمياء", "نبذة", 5000, 10))))
                    .andExpect(status().isCreated());

            // Bind Staff A to Teacher A with CONTENT bundle (CONTENT_WRITE + VIDEO_UPLOAD)
            mockMvc.perform(post("/api/v1/teacher/staff")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new AddStaffRequest(staffAId))))
                    .andExpect(status().isCreated());

            mockMvc.perform(put("/api/v1/teacher/staff/" + staffAId + "/permissions/bundle/CONTENT")
                            .header("Authorization", "Bearer " + teacherAToken))
                    .andExpect(status().isOk());

            // Create Courses & Sections for Tenant A & Tenant B
            courseAId = createCourse(teacherAToken, "فيزياء الثانوية", "les-phys-course", CourseGradeLevel.SEC_3);
            sectionAId = createSection(teacherAToken, courseAId, "الوحدة الأولى: الكهربية");

            courseBId = createCourse(teacherBToken, "كيمياء الثانوية", "les-chem-course", CourseGradeLevel.SEC_3);
            sectionBId = createSection(teacherBToken, courseBId, "الوحدة الأولى: العناصر");

            fixtureReady = true;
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

    private UUID createCourse(String token, String title, String slug, CourseGradeLevel grade) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/teacher/courses")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateCourseRequest(
                                title, slug, "وصف", grade, null, 10000, "EGP"))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/id").asText());
    }

    private UUID createSection(String token, UUID courseId, String title) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/sections")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateSectionRequest(title, null))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/id").asText());
    }

    private record VideoTicketRef(UUID assetId, String providerVideoId) {}

    private VideoTicketRef createVideoUploadTicket(String token, String title) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/teacher/videos/uploads")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"" + title + "\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode data = objectMapper.readTree(res.getResponse().getContentAsString()).at("/data");
        return new VideoTicketRef(
                UUID.fromString(data.get("assetId").asText()),
                data.get("providerVideoId").asText()
        );
    }

    private void transitionVideoViaWebhook(String providerVideoId, String statusValue, Integer durationSec) throws Exception {
        String payload = String.format(
                "{\"providerVideoId\":\"%s\",\"status\":\"%s\",\"durationSec\":%s}",
                providerVideoId, statusValue, durationSec != null ? durationSec : "null"
        );
        String sig = MockVideoProvider.signMockWebhook(payload.getBytes(StandardCharsets.UTF_8));
        mockMvc.perform(post("/api/v1/webhooks/video")
                        .header("Signature", sig)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("CAT-003 DoD + CAT-006 Full Lifecycle: Lesson media readiness gate, attachments, ordering, approve != publish, content_reviews + audit_log, soft delete & restore")
    void fullLessonAndPublishingWorkflowLifecycle() throws Exception {
        // 1. Moderator creates a pending video upload ticket (status = UPLOADING)
        VideoTicketRef videoA = createVideoUploadTicket(staffAToken, "فيديو قانون أوم");

        // 2. Moderator creates Lesson 1 linked to videoA (still UPLOADING) with explicit freePreview = true
        CreateLessonRequest createReq1 = new CreateLessonRequest(
                "الدرس الأول: قانون أوم للدوائر المغلقة",
                "شرح مفصل مع أمثلة محلولة",
                null,
                true,
                5,
                videoA.assetId()
        );
        MvcResult l1Res = mockMvc.perform(post("/api/v1/teacher/courses/" + courseAId + "/sections/" + sectionAId + "/lessons")
                        .header("Authorization", "Bearer " + staffAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createReq1)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andExpect(jsonPath("$.data.freePreview").value(true))
                .andExpect(jsonPath("$.data.maxViews").value(5))
                .andExpect(jsonPath("$.data.videoAssetId").value(videoA.assetId().toString()))
                .andExpect(jsonPath("$.data.videoStatus").value("UPLOADING"))
                .andExpect(jsonPath("$.data.sortOrder").value(0))
                .andReturn();
        UUID lesson1Id = UUID.fromString(objectMapper.readTree(l1Res.getResponse().getContentAsString()).at("/data/id").asText());

        // 3. Moderator adds a PDF attachment & unsafe attachment is rejected
        CreateLessonAttachmentRequest pdfReq = new CreateLessonAttachmentRequest(
                "teachers/" + teacherAId + "/lessons/" + lesson1Id + "/ohm-law.pdf",
                "ملخص-قانون-أوم.pdf",
                "application/pdf",
                128_000L
        );
        MvcResult attachRes = mockMvc.perform(post("/api/v1/teacher/courses/" + courseAId + "/lessons/" + lesson1Id + "/attachments")
                        .header("Authorization", "Bearer " + staffAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(pdfReq)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.fileName").value("ملخص-قانون-أوم.pdf"))
                .andReturn();
        UUID attachmentId = UUID.fromString(objectMapper.readTree(attachRes.getResponse().getContentAsString()).at("/data/id").asText());

        // Reject unsafe HTML attachment
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseAId + "/lessons/" + lesson1Id + "/attachments")
                        .header("Authorization", "Bearer " + staffAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateLessonAttachmentRequest(
                                "teachers/xss.html", "xss.html", "text/html", 512L))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("GEN-002"));

        // 4. Create Lesson 2 (without video) and test atomic reordering
        MvcResult l2Res = mockMvc.perform(post("/api/v1/teacher/courses/" + courseAId + "/sections/" + sectionAId + "/lessons")
                        .header("Authorization", "Bearer " + staffAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateLessonRequest(
                                "الدرس الثاني: توصيل المقاومات", null, null, false, null, null))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.sortOrder").value(1))
                .andReturn();
        UUID lesson2Id = UUID.fromString(objectMapper.readTree(l2Res.getResponse().getContentAsString()).at("/data/id").asText());

        mockMvc.perform(put("/api/v1/teacher/courses/" + courseAId + "/sections/" + sectionAId + "/lessons/reorder")
                        .header("Authorization", "Bearer " + staffAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ReorderLessonsRequest(List.of(lesson2Id, lesson1Id)))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(lesson2Id.toString()))
                .andExpect(jsonPath("$.data[0].sortOrder").value(0))
                .andExpect(jsonPath("$.data[1].id").value(lesson1Id.toString()))
                .andExpect(jsonPath("$.data[1].sortOrder").value(1));

        // 5. CAT-006: Direct DRAFT -> PUBLISH is forbidden
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseAId + "/lessons/" + lesson1Id + "/publish")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isConflict()) // Media not ready is checked first; let's also test after media ready below
                .andExpect(jsonPath("$.code").value("CAT-012"));

        // 6. Moderator submits Lesson 1 -> PENDING_REVIEW
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseAId + "/lessons/" + lesson1Id + "/submit")
                        .header("Authorization", "Bearer " + staffAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"تم تجهيز الدرس والملخص\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING_REVIEW"))
                .andExpect(jsonPath("$.data.submittedBy").value(staffAId.toString()))
                .andExpect(jsonPath("$.data.submittedAt").isNotEmpty());

        // 7. BR-02: Moderator CANNOT approve, reject, publish, or soft-delete
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseAId + "/lessons/" + lesson1Id + "/approve")
                        .header("Authorization", "Bearer " + staffAToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseAId + "/lessons/" + lesson1Id + "/publish")
                        .header("Authorization", "Bearer " + staffAToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/v1/teacher/courses/" + courseAId + "/lessons/" + lesson1Id)
                        .header("Authorization", "Bearer " + staffAToken))
                .andExpect(status().isForbidden());

        // 8. CAT-003 DoD: Teacher CANNOT approve Lesson 1 while videoA is still UPLOADING!
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseAId + "/lessons/" + lesson1Id + "/approve")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CAT-012"));

        // 9. Reject without note -> 400 CAT-016; Reject with note -> REJECTED
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseAId + "/lessons/" + lesson1Id + "/reject")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CAT-016"));

        mockMvc.perform(post("/api/v1/teacher/courses/" + courseAId + "/lessons/" + lesson1Id + "/reject")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"انتظر اكتمال معالجة الفيديو ثم أعد الإرسال\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("REJECTED"))
                .andExpect(jsonPath("$.data.reviewedBy").value(teacherAId.toString()))
                .andExpect(jsonPath("$.data.reviewNote").value("انتظر اكتمال معالجة الفيديو ثم أعد الإرسال"));

        // 10. Real MED-004 Webhook transitions videoA -> READY (duration = 1240 sec)
        mockVideoProvider.simulateState(
                videoA.providerVideoId(),
                VideoProcessingStatus.READY,
                100,
                1240,
                50_000_000L,
                List.of("360p", "480p", "720p"),
                null
        );
        transitionVideoViaWebhook(videoA.providerVideoId(), "READY", 1240);

        // Moderator resubmits Lesson 1
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseAId + "/lessons/" + lesson1Id + "/submit")
                        .header("Authorization", "Bearer " + staffAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING_REVIEW"));

        // 11. CAT-006: Even with READY video, PENDING_REVIEW -> PUBLISH directly is FORBIDDEN (must APPROVE first!)
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseAId + "/lessons/" + lesson1Id + "/publish")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CAT-011"));

        // 12. Teacher APPROVES Lesson 1 -> APPROVED (separate from PUBLISH!)
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseAId + "/lessons/" + lesson1Id + "/approve")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"مراجعة ممتازة وموافق عليه\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("APPROVED"))
                .andExpect(jsonPath("$.data.approvedBy").value(teacherAId.toString()))
                .andExpect(jsonPath("$.data.approvedAt").isNotEmpty())
                .andExpect(jsonPath("$.data.publishedAt").isEmpty())
                .andExpect(jsonPath("$.data.videoStatus").value("READY"))
                .andExpect(jsonPath("$.data.videoDurationSec").value(1240));

        // 13. Teacher PUBLISHES Lesson 1 -> PUBLISHED
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseAId + "/lessons/" + lesson1Id + "/publish")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PUBLISHED"))
                .andExpect(jsonPath("$.data.publishedBy").value(teacherAId.toString()))
                .andExpect(jsonPath("$.data.publishedAt").isNotEmpty());

        // 14. Teacher SOFT DELETES Lesson 1 -> ARCHIVED + deletedAt populated
        mockMvc.perform(delete("/api/v1/teacher/courses/" + courseAId + "/lessons/" + lesson1Id)
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ARCHIVED"))
                .andExpect(jsonPath("$.data.deletedAt").isNotEmpty())
                .andExpect(jsonPath("$.data.archivedBy").value(teacherAId.toString()));

        // 15. Teacher RESTORES Lesson 1 -> DRAFT + deletedAt/publishedAt cleared
        mockMvc.perform(patch("/api/v1/teacher/courses/" + courseAId + "/lessons/" + lesson1Id + "/restore")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andExpect(jsonPath("$.data.deletedAt").isEmpty())
                .andExpect(jsonPath("$.data.publishedAt").isEmpty());

        // Remove attachment now that lesson is DRAFT again
        mockMvc.perform(delete("/api/v1/teacher/courses/" + courseAId + "/lessons/" + lesson1Id + "/attachments/" + attachmentId)
                        .header("Authorization", "Bearer " + staffAToken))
                .andExpect(status().isOk());

        // 16. Verify immutable workflow audit trail in BOTH content_reviews and audit_log (CAT-006 DoD)
        List<String> reviewActions = jdbcClient.sql(
                        "SELECT action FROM content_reviews WHERE entity_type = 'LESSON' AND entity_id = :id ORDER BY id ASC")
                .param("id", lesson1Id)
                .query(String.class)
                .list();

        assertThat(reviewActions).containsExactly(
                "SUBMIT", "REJECT", "SUBMIT", "APPROVE", "PUBLISH", "ARCHIVE", "RESTORE"
        );

        Integer auditCount = jdbcClient.sql(
                        "SELECT COUNT(*) FROM audit_log WHERE entity_type = 'LESSON' AND entity_id = :id")
                .param("id", lesson1Id.toString())
                .query(Integer.class)
                .single();
        assertThat(auditCount).isGreaterThanOrEqualTo(9);
    }

    @Test
    @DisplayName("CAT-006 Course Workflow: SUBMIT -> APPROVE -> PUBLISH enforces separation & logs content_reviews")
    void coursePublishingWorkflowEnforcedAndAudited() throws Exception {
        UUID courseId = createCourse(staffAToken, "كورس المراجعة النهائية", "final-rev-course", CourseGradeLevel.SEC_3);

        // Direct publish from DRAFT forbidden
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/publish")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CAT-003"));

        // Moderator submits
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/submit")
                        .header("Authorization", "Bearer " + staffAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING_REVIEW"));

        // Moderator cannot approve or publish (BR-02)
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/approve")
                        .header("Authorization", "Bearer " + staffAToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/publish")
                        .header("Authorization", "Bearer " + staffAToken))
                .andExpect(status().isForbidden());

        // Direct publish from PENDING_REVIEW forbidden
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/publish")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CAT-003"));

        // Teacher approves -> APPROVED
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/approve")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"كورس جاهز للنشر\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("APPROVED"))
                .andExpect(jsonPath("$.data.approvedBy").value(teacherAId.toString()));

        // Teacher publishes -> PUBLISHED
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/publish")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PUBLISHED"))
                .andExpect(jsonPath("$.data.publishedAt").isNotEmpty());

        List<String> courseReviews = jdbcClient.sql(
                        "SELECT action FROM content_reviews WHERE entity_type = 'COURSE' AND entity_id = :id ORDER BY id ASC")
                .param("id", courseId)
                .query(String.class)
                .list();
        assertThat(courseReviews).containsExactly("SUBMIT", "APPROVE", "PUBLISH");
    }

    @Test
    @DisplayName("CAT-003 Anti-IDOR & Scope: Teacher B cannot attach Teacher A's video asset or a FAILED video asset")
    void crossTenantVideoBindingAndFailedVideoRejected() throws Exception {
        VideoTicketRef videoA = createVideoUploadTicket(teacherAToken, "فيديو سري للأستاذ أ");

        // Teacher B tries to attach Teacher A's video asset to Teacher B's lesson -> MUST FAIL (400 CAT-013)
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseBId + "/sections/" + sectionBId + "/lessons")
                        .header("Authorization", "Bearer " + teacherBToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateLessonRequest(
                                "محاولة سرقة فيديو", null, null, false, null, videoA.assetId()))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CAT-013"));

        // Video B fails processing -> cannot be attached to a lesson
        VideoTicketRef videoBFailed = createVideoUploadTicket(teacherBToken, "فيديو تالف");
        transitionVideoViaWebhook(videoBFailed.providerVideoId(), "FAILED", null);

        mockMvc.perform(post("/api/v1/teacher/courses/" + courseBId + "/sections/" + sectionBId + "/lessons")
                        .header("Authorization", "Bearer " + teacherBToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateLessonRequest(
                                "درس بفيديو فاشل", null, null, false, null, videoBFailed.assetId()))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CAT-013"));
    }
}
