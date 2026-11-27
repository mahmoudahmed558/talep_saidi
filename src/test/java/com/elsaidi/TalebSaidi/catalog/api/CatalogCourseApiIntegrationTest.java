package com.elsaidi.TalebSaidi.catalog.api;

import com.elsaidi.TalebSaidi.catalog.domain.CourseGradeLevel;
import com.elsaidi.TalebSaidi.common.security.PermissionBundle;
import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.common.security.StaffPermission;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.identity.api.LoginRequest;
import com.elsaidi.TalebSaidi.identity.api.UserAccountView;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.GradeLevel;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.teacherspace.api.CreateTeacherSpaceRequest;
import com.elsaidi.TalebSaidi.teacherspace.api.InviteStaffRequest;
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
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Integration tests for CAT-001 (Course Aggregate):
 * CRUD lifecycle, per-tenant slug uniqueness vs allowed cross-tenant identical slug,
 * optimistic locking conflict detection, archival/restore, moderator CONTENT_WRITE enforcement,
 * cross-tenant ownership isolation (404), and immutable audit logging.
 */
@SpringBootTest
@EnabledIf("isPostgres18Available")
@TestPropertySource(properties = "app.dev-seed.enabled=false")
class CatalogCourseApiIntegrationTest {

    private static Postgres18TestServer postgres;

    @Autowired private WebApplicationContext webApplicationContext;
    @Autowired private UserLifecycleService userLifecycleService;
    @Autowired private PasswordHashService passwordHashService;
    @Autowired private RateLimitStore rateLimitStore;
    @Autowired private JdbcClient jdbcClient;

    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper();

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
    void setUp() {
        rateLimitStore.resetLocalCounters();
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    @Test
    @DisplayName("CAT-001: Scoped course CRUD, per-tenant slug, optimistic lock, archive/restore, and role/ownership security")
    void courseCrudAndOwnership_fullFlow() throws Exception {
        String pass = "CatalogPass#2026";
        String hash = passwordHashService.hash(pass);

        userLifecycleService.createAccount("01011223301", "cat1-sa@test.com", hash, "Admin", UserRole.SUPER_ADMIN, true);
        String adminToken = loginAndGetToken("01011223301", pass);

        UserAccountView teacherA = userLifecycleService.createAccount("01011223302", "cat1-ta@test.com", hash, "أ. علاء", UserRole.TEACHER, true);
        String teacherAToken = loginAndGetToken("01011223302", pass);

        UserAccountView teacherB = userLifecycleService.createAccount("01011223303", "cat1-tb@test.com", hash, "أ. ياسر", UserRole.TEACHER, true);
        String teacherBToken = loginAndGetToken("01011223303", pass);

        userLifecycleService.createStudentAccount("01011223304", null, hash, "طالب", GradeLevel.SEC_3, "المنيا", null, true);
        String studentToken = loginAndGetToken("01011223304", pass);

        createSpace(adminToken, teacherA.id(), "أ. علاء", "alaa-physics", "فيزياء");
        createSpace(adminToken, teacherB.id(), "أ. ياسر", "yasser-chem", "كيمياء");

        // Invite two assistants for Teacher A: one with CONTENT_WRITE, one with ESSAY_GRADE only
        mockMvc.perform(post("/api/v1/teacher/staff/invite")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new InviteStaffRequest(
                                "مساعد محتوى", "01011223351", null, "ModPass#2026", PermissionBundle.CONTENT, null))))
                .andExpect(status().isCreated());
        String contentModToken = loginAndGetToken("01011223351", "ModPass#2026");

        mockMvc.perform(post("/api/v1/teacher/staff/invite")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new InviteStaffRequest(
                                "مساعد تصحيح فقط", "01011223352", null, "ModPass#2026", null, Set.of(StaffPermission.ESSAY_GRADE)))))
                .andExpect(status().isCreated());
        String gradingOnlyModToken = loginAndGetToken("01011223352", "ModPass#2026");

        // 1. Assistant WITH CONTENT_WRITE creates a DRAFT course inside Teacher A's space (subject inherited!)
        CreateCourseRequest createReq = new CreateCourseRequest(
                "الفصل الأول: التيار الكهربي",
                "electric-current-ch1",
                "شرح ومراجعة شاملة لقانون أوم",
                CourseGradeLevel.SEC_3,
                "covers/ch1.jpg",
                15000,
                "EGP"
        );
        MvcResult createRes = mockMvc.perform(post("/api/v1/teacher/courses")
                        .header("Authorization", "Bearer " + contentModToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createReq)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.teacherId").value(teacherA.id().toString()))
                .andExpect(jsonPath("$.data.subject").value("فيزياء"))
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andExpect(jsonPath("$.data.priceMinor").value(15000))
                .andExpect(jsonPath("$.data.currency").value("EGP"))
                .andExpect(jsonPath("$.data.version").value(0))
                .andReturn();

        UUID courseId = UUID.fromString(objectMapper.readTree(createRes.getResponse().getContentAsString()).at("/data/id").asText());

        // 2. Duplicate slug inside SAME teacher space fails with 409 CAT-002
        mockMvc.perform(post("/api/v1/teacher/courses")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createReq)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CAT-002"));

        // 3. SAME slug in Teacher B's space succeeds (slug uniqueness is scoped per teacher!)
        mockMvc.perform(post("/api/v1/teacher/courses")
                        .header("Authorization", "Bearer " + teacherBToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createReq)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.teacherId").value(teacherB.id().toString()))
                .andExpect(jsonPath("$.data.subject").value("كيمياء"));

        // 4. Grading-only assistant & Student CANNOT create or view courses (403 FORBIDDEN)
        mockMvc.perform(post("/api/v1/teacher/courses")
                        .header("Authorization", "Bearer " + gradingOnlyModToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateCourseRequest(
                                "Blocked", "blocked-slug", null, CourseGradeLevel.SEC_3, null, 0, "EGP"))))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/teacher/courses")
                        .header("Authorization", "Bearer " + gradingOnlyModToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/teacher/courses")
                        .header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isForbidden());

        // 5. Update course with stale optimistic lock version fails with 409 BIZ-001; valid update increments version
        mockMvc.perform(put("/api/v1/teacher/courses/" + courseId)
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateCourseRequest(
                                "Stale", null, null, null, null, null, null, 99L))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BIZ-001"));

        mockMvc.perform(put("/api/v1/teacher/courses/" + courseId)
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateCourseRequest(
                                "الفصل الأول المحدث", "electric-current-v2", "وصف محدث", CourseGradeLevel.SEC_3, null, 18000, "EGP", 0L))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.title").value("الفصل الأول المحدث"))
                .andExpect(jsonPath("$.data.slug").value("electric-current-v2"))
                .andExpect(jsonPath("$.data.priceMinor").value(18000))
                .andExpect(jsonPath("$.data.version").value(1));

        // 6. Cross-tenant isolation: Teacher B CANNOT read, update, or archive Teacher A's course (404 CAT-001)
        mockMvc.perform(get("/api/v1/teacher/courses/" + courseId)
                        .header("Authorization", "Bearer " + teacherBToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CAT-001"));
        mockMvc.perform(get("/api/v1/teacher/courses")
                        .header("Authorization", "Bearer " + teacherBToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content", hasSize(1)))
                .andExpect(jsonPath("$.data.content[0].slug").value("electric-current-ch1"));

        // 7. Assistant CANNOT archive course (owner TEACHER only -> 403), whereas Teacher A archives & restores cleanly!
        mockMvc.perform(patch("/api/v1/teacher/courses/" + courseId + "/archive")
                        .header("Authorization", "Bearer " + contentModToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(patch("/api/v1/teacher/courses/" + courseId + "/archive")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ARCHIVED"));

        // Archived course rejects draft edits (400 CAT-003)
        mockMvc.perform(put("/api/v1/teacher/courses/" + courseId)
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateCourseRequest(
                                "Should fail", null, null, null, null, null, null))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CAT-003"));

        mockMvc.perform(patch("/api/v1/teacher/courses/" + courseId + "/restore")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DRAFT"));

        // 8. Verify immutable audit_log trail for course actions
        List<String> actions = jdbcClient.sql("""
                        SELECT action FROM audit_log
                        WHERE entity_type = 'COURSE' AND entity_id = :id
                        ORDER BY id ASC
                        """)
                .param("id", courseId.toString())
                .query(String.class)
                .list();
        assertThat(actions).containsExactly(
                "COURSE_CREATED",
                "COURSE_UPDATED",
                "COURSE_ARCHIVED",
                "COURSE_RESTORED_TO_DRAFT"
        );
    }

    private void createSpace(String adminToken, UUID teacherId, String name, String slug, String subject) throws Exception {
        mockMvc.perform(post("/api/v1/admin/teachers")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                teacherId, name, slug, subject, null, 5000, 5))))
                .andExpect(status().isCreated());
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
