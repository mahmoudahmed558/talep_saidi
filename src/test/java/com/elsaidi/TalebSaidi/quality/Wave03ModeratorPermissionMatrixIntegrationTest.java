package com.elsaidi.TalebSaidi.quality;

import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.common.security.StaffPermission;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.identity.api.UserAccountView;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.teacherspace.api.CreateTeacherSpaceRequest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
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

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Repair Wave 03 (ISS-09B) Comprehensive 7-Permission Moderator Matrix Integration Test on real PostgreSQL 18.6.
 *
 * <p>Verifies:
 * <ol>
 *   <li>All 7 single-permission Moderator accounts (each holding strictly 1 of the 7 {@link StaffPermission} keys):
 *       own allowed API returns 200/201, unauthorized permission APIs return 403, owner-only endpoints return 403,
 *       and cross-tenant Teacher B resources return 403/404.</li>
 *   <li>A FULL-7 Moderator account can access all 7 permitted workflows while STILL receiving 403 on every
 *       owner-only endpoint (approve/publish/archive, enrollment mutations, activation codes, team/staff).</li>
 *   <li>Live mid-session permission revocation immediately flips previously allowed APIs from 200/201 to 403
 *       without requiring re-login.</li>
 * </ol></p>
 */
@SpringBootTest
@EnabledIf("com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer#isAvailable")
@TestPropertySource(properties = "app.dev-seed.enabled=false")
class Wave03ModeratorPermissionMatrixIntegrationTest {

    private static Postgres18TestServer postgres;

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

    @Autowired private WebApplicationContext context;
    @Autowired private UserLifecycleService userLifecycleService;
    @Autowired private PasswordHashService passwordHashService;
    @Autowired private RateLimitStore rateLimitStore;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    @DisplayName("ISS-09B: All 7 single-permission Moderators + FULL-7 Moderator + owner-only + cross-tenant + live revocation")
    void sevenPermissionMatrix_full7_ownerOnly_crossTenant_andLiveRevocation() throws Exception {
        MockMvc mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        rateLimitStore.resetLocalCounters();

        String runId = String.format(Locale.ROOT, "%06d", Math.abs(UUID.randomUUID().hashCode() % 800000) + 100000);
        String pass = "Wave03#ModPass";
        String hash = passwordHashService.hash(pass);

        userLifecycleService.createAccount("010" + runId + "01", "w3-admin-" + runId + "@saidi.eg", hash, "مدير", UserRole.SUPER_ADMIN, true);
        String adminToken = login(mockMvc, "010" + runId + "01", pass);

        UserAccountView teacherA = userLifecycleService.createAccount("010" + runId + "02", "w3-ta-" + runId + "@saidi.eg", hash, "أستاذ أ", UserRole.TEACHER, true);
        UserAccountView teacherB = userLifecycleService.createAccount("010" + runId + "03", "w3-tb-" + runId + "@saidi.eg", hash, "أستاذ ب", UserRole.TEACHER, true);
        UserAccountView student = userLifecycleService.createAccount("010" + runId + "04", "w3-st-" + runId + "@saidi.eg", hash, "طالب اختبار", UserRole.STUDENT, true);

        createTeacherSpace(mockMvc, adminToken, teacherA.id(), "ديوان أستاذ أ", "w3-ta-" + runId);
        createTeacherSpace(mockMvc, adminToken, teacherB.id(), "ديوان أستاذ ب", "w3-tb-" + runId);

        String teacherAToken = login(mockMvc, "010" + runId + "02", pass);
        String teacherBToken = login(mockMvc, "010" + runId + "03", pass);

        // Seed baseline resources in Teacher A & Teacher B spaces
        String courseAId = createCourse(mockMvc, teacherAToken, "فيزياء أ — مقرر اختبار");
        String courseBId = createCourse(mockMvc, teacherBToken, "كيمياء ب — مقرر معزول");
        String examAId = createExam(mockMvc, teacherAToken, courseAId, "امتحان أ التجريبي");
        String videoBId = createVideoTicket(mockMvc, teacherBToken, "فيديو أستاذ ب المعزول");

        // Provision 7 single-permission Moderators in Teacher A's space
        Map<StaffPermission, String> singleTokens = new EnumMap<>(StaffPermission.class);
        Map<StaffPermission, UUID> singleUserIds = new EnumMap<>(StaffPermission.class);
        int idx = 10;
        for (StaffPermission perm : StaffPermission.values()) {
            String phone = "011" + runId + String.format(Locale.ROOT, "%02d", idx++);
            UUID staffUserId = inviteModeratorWithPermissions(
                    mockMvc, teacherAToken, "معاون " + perm.name(), phone, pass, List.of(perm.name()));
            singleUserIds.put(perm, staffUserId);
            singleTokens.put(perm, login(mockMvc, phone, pass));
        }

        // Provision 1 FULL-7 Moderator
        String fullPhone = "011" + runId + "99";
        UUID fullUserId = inviteModeratorWithPermissions(
                mockMvc,
                teacherAToken,
                "معاون كامل الصلاحيات",
                fullPhone,
                pass,
                List.of("CONTENT_WRITE", "VIDEO_UPLOAD", "QUESTION_WRITE", "EXAM_DRAFT", "ESSAY_GRADE", "STUDENTS_VIEW", "REPORTS_VIEW")
        );
        String fullToken = login(mockMvc, fullPhone, pass);

        // 1. Verify /api/v1/teacher/scope returns exact live permission set for each single-permission Moderator
        for (StaffPermission perm : StaffPermission.values()) {
            MvcResult scopeRes = mockMvc.perform(get("/api/v1/teacher/scope")
                            .header("Authorization", "Bearer " + singleTokens.get(perm)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.owner").value(false))
                    .andReturn();
            JsonNode permsNode = objectMapper.readTree(scopeRes.getResponse().getContentAsString()).at("/data/effectivePermissions");
            assertThat(permsNode.size()).isEqualTo(1);
            assertThat(permsNode.get(0).asText()).isEqualTo(perm.name());
        }

        // 2. CONTENT_WRITE-only Moderator
        String contentToken = singleTokens.get(StaffPermission.CONTENT_WRITE);
        mockMvc.perform(get("/api/v1/teacher/courses").header("Authorization", "Bearer " + contentToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/teacher/learning-paths").header("Authorization", "Bearer " + contentToken))
                .andExpect(status().isOk());
        // Cannot mint video upload ticket without VIDEO_UPLOAD
        mockMvc.perform(post("/api/v1/teacher/videos/uploads")
                        .header("Authorization", "Bearer " + contentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"ممنوع\",\"expectedSizeBytes\":1024}"))
                .andExpect(status().isForbidden());
        // Cannot access questions, assessments, grading, students, reports
        mockMvc.perform(get("/api/v1/teacher/questions").header("Authorization", "Bearer " + contentToken)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/teacher/assessments").header("Authorization", "Bearer " + contentToken)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/teacher/grading/queue").header("Authorization", "Bearer " + contentToken)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/teacher/enrollments").header("Authorization", "Bearer " + contentToken)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/teacher/grading/reports/exams/" + examAId + "/summary").header("Authorization", "Bearer " + contentToken)).andExpect(status().isForbidden());
        // Cross-tenant Teacher B course blocked (403/404)
        int crossCourseStatus = mockMvc.perform(get("/api/v1/teacher/courses/" + courseBId)
                        .header("Authorization", "Bearer " + contentToken))
                .andReturn().getResponse().getStatus();
        assertThat(crossCourseStatus).isIn(403, 404);

        // 3. VIDEO_UPLOAD-only Moderator (works standalone WITHOUT CONTENT_WRITE!)
        String videoToken = singleTokens.get(StaffPermission.VIDEO_UPLOAD);
        mockMvc.perform(get("/api/v1/teacher/videos").header("Authorization", "Bearer " + videoToken))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/teacher/videos/uploads")
                        .header("Authorization", "Bearer " + videoToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"فيديو مستقل\",\"expectedSizeBytes\":2048}"))
                .andExpect(status().isCreated());
        // Cannot access courses without CONTENT_WRITE
        mockMvc.perform(get("/api/v1/teacher/courses").header("Authorization", "Bearer " + videoToken)).andExpect(status().isForbidden());
        // Cross-tenant Teacher B video blocked (403/404)
        int crossVideoStatus = mockMvc.perform(get("/api/v1/teacher/videos/" + videoBId)
                        .header("Authorization", "Bearer " + videoToken))
                .andReturn().getResponse().getStatus();
        assertThat(crossVideoStatus).isIn(403, 404);

        // 4. QUESTION_WRITE-only Moderator
        String questionToken = singleTokens.get(StaffPermission.QUESTION_WRITE);
        mockMvc.perform(get("/api/v1/teacher/questions").header("Authorization", "Bearer " + questionToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/teacher/assessments").header("Authorization", "Bearer " + questionToken)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/teacher/courses").header("Authorization", "Bearer " + questionToken)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/teacher/videos").header("Authorization", "Bearer " + questionToken)).andExpect(status().isForbidden());

        // 5. EXAM_DRAFT-only Moderator
        String examToken = singleTokens.get(StaffPermission.EXAM_DRAFT);
        mockMvc.perform(get("/api/v1/teacher/assessments").header("Authorization", "Bearer " + examToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/teacher/questions").header("Authorization", "Bearer " + examToken)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/teacher/grading/reports/exams/" + examAId + "/summary").header("Authorization", "Bearer " + examToken)).andExpect(status().isForbidden());

        // 6. ESSAY_GRADE-only Moderator
        String gradeToken = singleTokens.get(StaffPermission.ESSAY_GRADE);
        mockMvc.perform(get("/api/v1/teacher/grading/queue").header("Authorization", "Bearer " + gradeToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/teacher/courses").header("Authorization", "Bearer " + gradeToken)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/teacher/enrollments").header("Authorization", "Bearer " + gradeToken)).andExpect(status().isForbidden());

        // 7. STUDENTS_VIEW-only Moderator (Read-Only!)
        String studentsToken = singleTokens.get(StaffPermission.STUDENTS_VIEW);
        mockMvc.perform(get("/api/v1/teacher/enrollments").header("Authorization", "Bearer " + studentsToken))
                .andExpect(status().isOk());
        // Cannot mutate enrollments (owner-only!)
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseAId + "/enrollments/manual")
                        .header("Authorization", "Bearer " + studentsToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"studentId\":\"" + student.id() + "\",\"reason\":\"ممنوع\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch("/api/v1/teacher/courses/" + courseAId + "/enrollments/students/" + student.id() + "/suspend")
                        .header("Authorization", "Bearer " + studentsToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"ممنوع\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/teacher/courses").header("Authorization", "Bearer " + studentsToken)).andExpect(status().isForbidden());

        // 8. REPORTS_VIEW-only Moderator (works WITHOUT EXAM_DRAFT!)
        String reportsToken = singleTokens.get(StaffPermission.REPORTS_VIEW);
        mockMvc.perform(get("/api/v1/teacher/assessments").header("Authorization", "Bearer " + reportsToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/teacher/grading/reports/exams/" + examAId + "/summary").header("Authorization", "Bearer " + reportsToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/teacher/grading/reports/exams/" + examAId + "/questions-analytics").header("Authorization", "Bearer " + reportsToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/teacher/grading/reports/exams/" + examAId + "/students").header("Authorization", "Bearer " + reportsToken))
                .andExpect(status().isOk());
        // Cannot create exams even though listAssessments is readable for the report selector!
        Instant sAt = Instant.now().plus(2, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS);
        mockMvc.perform(post("/api/v1/teacher/assessments/exams")
                        .header("Authorization", "Bearer " + reportsToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format(Locale.ROOT,
                                "{\"courseId\":\"%s\",\"title\":\"ممنوع\",\"startsAt\":\"%s\",\"endsAt\":\"%s\",\"durationMin\":30,\"maxAttempts\":1,\"resultPolicy\":\"IMMEDIATE\",\"shuffleQuestions\":false,\"totalMarks\":0}",
                                courseAId, sAt, sAt.plus(2, ChronoUnit.HOURS))))
                .andExpect(status().isForbidden());

        // 9. FULL-7 Moderator: allowed on all 7 areas, STILL FORBIDDEN on every owner-only action!
        mockMvc.perform(get("/api/v1/teacher/courses").header("Authorization", "Bearer " + fullToken)).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/teacher/learning-paths").header("Authorization", "Bearer " + fullToken)).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/teacher/videos").header("Authorization", "Bearer " + fullToken)).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/teacher/questions").header("Authorization", "Bearer " + fullToken)).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/teacher/assessments").header("Authorization", "Bearer " + fullToken)).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/teacher/grading/queue").header("Authorization", "Bearer " + fullToken)).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/teacher/enrollments").header("Authorization", "Bearer " + fullToken)).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/teacher/grading/reports/exams/" + examAId + "/summary").header("Authorization", "Bearer " + fullToken)).andExpect(status().isOk());

        // Owner-only actions MUST ALWAYS return 403 for FULL-7 Moderator
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseAId + "/publish").header("Authorization", "Bearer " + fullToken)).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseAId + "/approve").header("Authorization", "Bearer " + fullToken)).andExpect(status().isForbidden());
        mockMvc.perform(patch("/api/v1/teacher/courses/" + courseAId + "/archive").header("Authorization", "Bearer " + fullToken)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/teacher/activation-batches").header("Authorization", "Bearer " + fullToken)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/teacher/team").header("Authorization", "Bearer " + fullToken)).andExpect(status().isForbidden());
        mockMvc.perform(patch("/api/v1/teacher/courses/" + courseAId + "/enrollments/students/" + student.id() + "/suspend")
                        .header("Authorization", "Bearer " + fullToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"ممنوع\"}"))
                .andExpect(status().isForbidden());

        // 10. Live mid-session revocation: revoke all permissions from FULL-7 Moderator without re-login
        replacePermissions(mockMvc, teacherAToken, fullUserId, List.of());

        mockMvc.perform(get("/api/v1/teacher/scope").header("Authorization", "Bearer " + fullToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.effectivePermissions").isEmpty());
        mockMvc.perform(get("/api/v1/teacher/courses").header("Authorization", "Bearer " + fullToken)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/teacher/videos").header("Authorization", "Bearer " + fullToken)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/teacher/questions").header("Authorization", "Bearer " + fullToken)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/teacher/assessments").header("Authorization", "Bearer " + fullToken)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/teacher/grading/queue").header("Authorization", "Bearer " + fullToken)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/teacher/enrollments").header("Authorization", "Bearer " + fullToken)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/teacher/grading/reports/exams/" + examAId + "/summary").header("Authorization", "Bearer " + fullToken)).andExpect(status().isForbidden());

        // Live mid-session grant: grant only VIDEO_UPLOAD back -> /videos immediately flips back to 200!
        replacePermissions(mockMvc, teacherAToken, fullUserId, List.of("VIDEO_UPLOAD"));
        mockMvc.perform(get("/api/v1/teacher/videos").header("Authorization", "Bearer " + fullToken)).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/teacher/courses").header("Authorization", "Bearer " + fullToken)).andExpect(status().isForbidden());

        assertThat(singleUserIds).hasSize(7);
    }

    private UUID inviteModeratorWithPermissions(
            MockMvc mockMvc,
            String teacherToken,
            String fullName,
            String phone,
            String password,
            List<String> permissions) throws Exception {
        String inviteBody = objectMapper.writeValueAsString(Map.of(
                "fullName", fullName,
                "phone", phone,
                "temporaryPassword", password,
                "bundle", "CONTENT"
        ));
        MvcResult res = mockMvc.perform(post("/api/v1/teacher/staff/invite")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(inviteBody))
                .andExpect(status().isCreated())
                .andReturn();
        UUID staffUserId = UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/staffUserId").asText());
        replacePermissions(mockMvc, teacherToken, staffUserId, permissions);
        return staffUserId;
    }

    private void replacePermissions(MockMvc mockMvc, String teacherToken, UUID staffUserId, List<String> permissions) throws Exception {
        String body = objectMapper.writeValueAsString(Map.of("permissions", permissions));
        mockMvc.perform(put("/api/v1/teacher/staff/" + staffUserId + "/permissions")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk());
    }

    private String createCourse(MockMvc mockMvc, String teacherToken, String title) throws Exception {
        String body = objectMapper.writeValueAsString(Map.of(
                "title", title,
                "gradeLevel", "SEC_3",
                "priceMinor", 10000,
                "currency", "EGP"
        ));
        MvcResult res = mockMvc.perform(post("/api/v1/teacher/courses")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/id").asText();
    }

    private String createExam(MockMvc mockMvc, String teacherToken, String courseId, String title) throws Exception {
        Instant startsAt = Instant.now().plus(1, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS);
        Instant endsAt = startsAt.plus(3, ChronoUnit.HOURS);
        String body = String.format(Locale.ROOT,
                "{\"courseId\":\"%s\",\"title\":\"%s\",\"startsAt\":\"%s\",\"endsAt\":\"%s\",\"durationMin\":45,\"maxAttempts\":1,\"resultPolicy\":\"IMMEDIATE\",\"shuffleQuestions\":false,\"totalMarks\":0}",
                courseId, title, startsAt, endsAt);
        MvcResult res = mockMvc.perform(post("/api/v1/teacher/assessments/exams")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/id").asText();
    }

    private String createVideoTicket(MockMvc mockMvc, String teacherToken, String title) throws Exception {
        String body = objectMapper.writeValueAsString(Map.of(
                "title", title,
                "expectedSizeBytes", 1024
        ));
        MvcResult res = mockMvc.perform(post("/api/v1/teacher/videos/uploads")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/assetId").asText();
    }

    private void createTeacherSpace(MockMvc mockMvc, String adminToken, UUID teacherId, String displayName, String slug) throws Exception {
        CreateTeacherSpaceRequest req = new CreateTeacherSpaceRequest(teacherId, displayName, slug, "الفيزياء", "نبذة", 5000, 15);
        mockMvc.perform(post("/api/v1/admin/teachers")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated());
    }

    private String login(MockMvc mockMvc, String phone, String password) throws Exception {
        String payload = "{\"phone\":\"" + phone + "\",\"password\":\"" + password + "\"}";
        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/accessToken/accessToken").asText();
    }
}
