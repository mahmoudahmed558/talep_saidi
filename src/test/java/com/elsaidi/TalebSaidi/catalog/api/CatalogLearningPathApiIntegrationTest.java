package com.elsaidi.TalebSaidi.catalog.api;

import com.elsaidi.TalebSaidi.catalog.domain.CourseGradeLevel;
import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.identity.api.LoginRequest;
import com.elsaidi.TalebSaidi.identity.api.UserAccountView;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.teacherspace.api.AddStaffRequest;
import com.elsaidi.TalebSaidi.teacherspace.api.CreateTeacherSpaceRequest;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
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
@DisplayName("Catalog Learning Path API Integration Tests (CAT-004)")
class CatalogLearningPathApiIntegrationTest {

    private static Postgres18TestServer postgres;

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private UserLifecycleService userLifecycleService;

    @Autowired
    private PasswordHashService passwordHashService;

    @Autowired
    private RateLimitStore rateLimitStore;

    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper();

    private static boolean fixtureReady = false;
    private static UUID teacherAId;
    private static UUID teacherBId;
    private static UUID staffAId;
    private static String teacherAToken;
    private static String teacherBToken;
    private static String staffAToken;
    private static UUID courseA1Id;
    private static UUID courseA2Id;
    private static UUID courseB1Id;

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
            String pass = "Secret#2026LP";
            String hash = passwordHashService.hash(pass);

            userLifecycleService.createAccount("01077110001", "lp-admin@test.com", hash, "SuperAdmin", UserRole.SUPER_ADMIN, true);
            String adminToken = loginAndGetToken("01077110001", pass);

            UserAccountView ta = userLifecycleService.createAccount("01077110002", "lp-ta@test.com", hash, "Teacher Alpha", UserRole.TEACHER, true);
            teacherAId = ta.id();
            teacherAToken = loginAndGetToken("01077110002", pass);

            UserAccountView tb = userLifecycleService.createAccount("01077110003", "lp-tb@test.com", hash, "Teacher Beta", UserRole.TEACHER, true);
            teacherBId = tb.id();
            teacherBToken = loginAndGetToken("01077110003", pass);

            UserAccountView sa = userLifecycleService.createAccount("01077110004", "lp-sa@test.com", hash, "Staff Alpha", UserRole.MODERATOR, true);
            staffAId = sa.id();
            staffAToken = loginAndGetToken("01077110004", pass);

            // Create spaces
            mockMvc.perform(post("/api/v1/admin/teachers")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                    teacherAId, "أستاذ أحمد", "lp-teacher-alpha", "فيزياء", "نبذة", 10000, 5))))
                    .andExpect(status().isCreated());

            mockMvc.perform(post("/api/v1/admin/teachers")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                    teacherBId, "أستاذ محمود", "lp-teacher-beta", "كيمياء", "نبذة", 10000, 5))))
                    .andExpect(status().isCreated());

            // Add staff to Teacher A space with CONTENT_WRITE
            mockMvc.perform(post("/api/v1/teacher/staff")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new AddStaffRequest(staffAId))))
                    .andExpect(status().isCreated());

            mockMvc.perform(put("/api/v1/teacher/staff/" + staffAId + "/permissions/bundle/CONTENT")
                            .header("Authorization", "Bearer " + teacherAToken))
                    .andExpect(status().isOk());

            // Seed courses for Teacher A
            courseA1Id = createCourse(teacherAToken, "كورس فيزياء 1", "physics-1", CourseGradeLevel.SEC_3, 10000);
            courseA2Id = createCourse(teacherAToken, "كورس فيزياء 2", "physics-2", CourseGradeLevel.SEC_3, 12000);

            // Seed course for Teacher B
            courseB1Id = createCourse(teacherBToken, "كورس كيمياء 1", "chem-1", CourseGradeLevel.SEC_3, 15000);

            fixtureReady = true;
        }
    }

    private String loginAndGetToken(String phone, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(phone, password, "fingerprint-lp", "Test Device"))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/accessToken/accessToken").asText();
    }

    private UUID createCourse(String token, String title, String slug, CourseGradeLevel gradeLevel, int priceMinor) throws Exception {
        CreateCourseRequest req = new CreateCourseRequest(title, slug, "وصف الكورس", gradeLevel, null, priceMinor, "EGP");
        MvcResult res = mockMvc.perform(post("/api/v1/teacher/courses")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/id").asText());
    }

    @Test
    @DisplayName("CAT-004 Lifecycle: Create path, verify course ownership, set & reorder courses, publish & archive")
    void fullLearningPathLifecycle() throws Exception {
        // 1. Create draft learning path
        CreateLearningPathRequest createReq = new CreateLearningPathRequest("مسار الفيزياء الشامل", "من البداية حتى المراجعة النهائية");
        MvcResult createRes = mockMvc.perform(post("/api/v1/teacher/learning-paths")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createReq)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.title").value("مسار الفيزياء الشامل"))
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andReturn();

        UUID pathId = UUID.fromString(objectMapper.readTree(createRes.getResponse().getContentAsString()).at("/data/id").asText());
        long version = objectMapper.readTree(createRes.getResponse().getContentAsString()).at("/data/version").asLong();

        // 2. Staff with CONTENT_WRITE can view and update path
        mockMvc.perform(get("/api/v1/teacher/learning-paths/" + pathId)
                        .header("Authorization", "Bearer " + staffAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.title").value("مسار الفيزياء الشامل"));

        UpdateLearningPathRequest updateReq = new UpdateLearningPathRequest("مسار فيزياء الثانوية المعدل", "وصف محدث", version);
        MvcResult updateRes = mockMvc.perform(put("/api/v1/teacher/learning-paths/" + pathId)
                        .header("Authorization", "Bearer " + staffAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.title").value("مسار فيزياء الثانوية المعدل"))
                .andReturn();

        // 3. CRITICAL CAT-004: Ownership check — attempt to assign Teacher B's course to Teacher A's path MUST FAIL
        SetLearningPathCoursesRequest hackReq = new SetLearningPathCoursesRequest(List.of(courseA1Id, courseB1Id));
        mockMvc.perform(put("/api/v1/teacher/learning-paths/" + pathId + "/courses")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(hackReq)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CAT-007"));

        // 4. Assign valid courses belonging to Teacher A
        SetLearningPathCoursesRequest validReq = new SetLearningPathCoursesRequest(List.of(courseA1Id, courseA2Id));
        mockMvc.perform(put("/api/v1/teacher/learning-paths/" + pathId + "/courses")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.courses.length()").value(2))
                .andExpect(jsonPath("$.data.courses[0].courseId").value(courseA1Id.toString()))
                .andExpect(jsonPath("$.data.courses[0].sortOrder").value(0))
                .andExpect(jsonPath("$.data.courses[1].courseId").value(courseA2Id.toString()))
                .andExpect(jsonPath("$.data.courses[1].sortOrder").value(1));

        // 5. Atomic reordering of courses in the path
        ReorderLearningPathCoursesRequest reorderReq = new ReorderLearningPathCoursesRequest(List.of(courseA2Id, courseA1Id));
        mockMvc.perform(put("/api/v1/teacher/learning-paths/" + pathId + "/courses/reorder")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(reorderReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.courses[0].courseId").value(courseA2Id.toString()))
                .andExpect(jsonPath("$.data.courses[0].sortOrder").value(0))
                .andExpect(jsonPath("$.data.courses[1].courseId").value(courseA1Id.toString()))
                .andExpect(jsonPath("$.data.courses[1].sortOrder").value(1));

        // Invalid reorder (missing course)
        mockMvc.perform(put("/api/v1/teacher/learning-paths/" + pathId + "/courses/reorder")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ReorderLearningPathCoursesRequest(List.of(courseA1Id)))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CAT-008"));

        // 6. Remove a course and check compaction
        mockMvc.perform(delete("/api/v1/teacher/learning-paths/" + pathId + "/courses/" + courseA2Id)
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.courses.length()").value(1))
                .andExpect(jsonPath("$.data.courses[0].courseId").value(courseA1Id.toString()))
                .andExpect(jsonPath("$.data.courses[0].sortOrder").value(0));

        // 7. Add course back
        mockMvc.perform(post("/api/v1/teacher/learning-paths/" + pathId + "/courses")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AddCourseToPathRequest(courseA2Id))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.courses.length()").value(2))
                .andExpect(jsonPath("$.data.courses[1].sortOrder").value(1));

        // 8. Publishing workflow (CAT-006): direct DRAFT -> PUBLISH forbidden, must go SUBMIT -> APPROVE -> PUBLISH
        mockMvc.perform(patch("/api/v1/teacher/learning-paths/" + pathId + "/publish")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CAT-009"));

        mockMvc.perform(post("/api/v1/teacher/learning-paths/" + pathId + "/submit")
                        .header("Authorization", "Bearer " + staffAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING_REVIEW"));

        mockMvc.perform(post("/api/v1/teacher/learning-paths/" + pathId + "/approve")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("APPROVED"));

        mockMvc.perform(patch("/api/v1/teacher/learning-paths/" + pathId + "/publish")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PUBLISHED"));

        // 9. Staff cannot archive learning path (BR-13)
        mockMvc.perform(patch("/api/v1/teacher/learning-paths/" + pathId + "/archive")
                        .header("Authorization", "Bearer " + staffAToken))
                .andExpect(status().isForbidden());

        // 10. Teacher owner archives and restores
        mockMvc.perform(patch("/api/v1/teacher/learning-paths/" + pathId + "/archive")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ARCHIVED"));

        mockMvc.perform(patch("/api/v1/teacher/learning-paths/" + pathId + "/restore")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DRAFT"));
    }
}
