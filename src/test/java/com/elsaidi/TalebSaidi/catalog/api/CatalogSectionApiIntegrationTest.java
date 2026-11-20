package com.elsaidi.TalebSaidi.catalog.api;

import com.elsaidi.TalebSaidi.catalog.domain.CourseGradeLevel;
import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.identity.api.LoginRequest;
import com.elsaidi.TalebSaidi.identity.api.UserAccountView;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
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

import java.util.List;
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
 * Integration proof for CAT-002 (Course Sections & Stable Ordering):
 * verifies section creation, positional insertion shifting, atomic reordering without duplicate sort_order,
 * hide/unhide visibility, validated same-teacher cross-course move, blocked cross-tenant move,
 * and blocked move when a section already owns lessons.
 */
@SpringBootTest
@EnabledIf("isPostgres18Available")
class CatalogSectionApiIntegrationTest {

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
    @DisplayName("CAT-002: Create, positional shift, atomic reorder, hide/unhide, and verified cross-course / cross-tenant move protection")
    void sectionOrderingVisibilityAndMoveValidation_success() throws Exception {
        String pass = "SectionPass#2026";
        String hash = passwordHashService.hash(pass);

        userLifecycleService.createAccount("01099112201", "sec-sa@test.com", hash, "Admin", UserRole.SUPER_ADMIN, true);
        String adminToken = loginAndGetToken("01099112201", pass);

        UserAccountView teacherA = userLifecycleService.createAccount("01099112202", "sec-ta@test.com", hash, "أ. وليد", UserRole.TEACHER, true);
        String teacherAToken = loginAndGetToken("01099112202", pass);

        UserAccountView teacherB = userLifecycleService.createAccount("01099112203", "sec-tb@test.com", hash, "أ. هاني", UserRole.TEACHER, true);
        String teacherBToken = loginAndGetToken("01099112203", pass);

        createSpace(adminToken, teacherA.id(), "أ. وليد", "waleed-arabic", "لغة عربية");
        createSpace(adminToken, teacherB.id(), "أ. هاني", "hany-history", "تاريخ");

        UUID courseA1 = createCourse(teacherAToken, "النحو الشامل", "nahw-comprehensive");
        UUID courseA2 = createCourse(teacherAToken, "البلاغة والأدب", "balagha-adab");
        UUID courseB1 = createCourse(teacherBToken, "تاريخ حديث", "modern-history");

        // 1. Create sections sequentially & with explicit positional insertion at index 1
        UUID sec1 = createSection(teacherAToken, courseA1, "الوحدة 1: المبتدأ والخبر", null);
        UUID sec3 = createSection(teacherAToken, courseA1, "الوحدة 3: التوابع", null);
        UUID sec2 = createSection(teacherAToken, courseA1, "الوحدة 2: إن وأخواتها", 1);

        // Order must now contiguously be [sec1(0), sec2(1), sec3(2)] with ZERO duplicates
        mockMvc.perform(get("/api/v1/teacher/courses/" + courseA1 + "/sections")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(3)))
                .andExpect(jsonPath("$.data[0].id").value(sec1.toString()))
                .andExpect(jsonPath("$.data[0].sortOrder").value(0))
                .andExpect(jsonPath("$.data[1].id").value(sec2.toString()))
                .andExpect(jsonPath("$.data[1].sortOrder").value(1))
                .andExpect(jsonPath("$.data[2].id").value(sec3.toString()))
                .andExpect(jsonPath("$.data[2].sortOrder").value(2));

        // 2. Reorder validation: reject duplicate IDs, missing sections, or foreign section IDs (400 CAT-005)
        UUID foreignSectionB = createSection(teacherBToken, courseB1, "قسم أستاذ ب", null);

        mockMvc.perform(put("/api/v1/teacher/courses/" + courseA1 + "/sections/reorder")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ReorderSectionsRequest(List.of(sec1, sec1, sec2)))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CAT-005"));

        mockMvc.perform(put("/api/v1/teacher/courses/" + courseA1 + "/sections/reorder")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ReorderSectionsRequest(List.of(sec1, sec2, foreignSectionB)))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CAT-005"));

        // 3. Valid atomic reorder to [sec3, sec1, sec2] succeeds cleanly under DEFERRABLE unique constraint
        mockMvc.perform(put("/api/v1/teacher/courses/" + courseA1 + "/sections/reorder")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ReorderSectionsRequest(List.of(sec3, sec1, sec2)))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(sec3.toString()))
                .andExpect(jsonPath("$.data[0].sortOrder").value(0))
                .andExpect(jsonPath("$.data[1].id").value(sec1.toString()))
                .andExpect(jsonPath("$.data[1].sortOrder").value(1))
                .andExpect(jsonPath("$.data[2].id").value(sec2.toString()))
                .andExpect(jsonPath("$.data[2].sortOrder").value(2));

        // 4. Rename, hide, and unhide section
        mockMvc.perform(put("/api/v1/teacher/courses/" + courseA1 + "/sections/" + sec2)
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateSectionRequest("الوحدة 2: إن وكان"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.title").value("الوحدة 2: إن وكان"));

        mockMvc.perform(patch("/api/v1/teacher/courses/" + courseA1 + "/sections/" + sec2 + "/hide")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.hidden").value(true));

        mockMvc.perform(patch("/api/v1/teacher/courses/" + courseA1 + "/sections/" + sec2 + "/unhide")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.hidden").value(false));

        // 5. Security: Teacher A CANNOT move sec2 into Teacher B's courseB1 (404 CAT-001)
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseA1 + "/sections/" + sec2 + "/move")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new MoveSectionRequest(courseB1))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CAT-001"));

        // 6. Integrity: Attach a lesson to sec1 and verify moving sec1 to courseA2 is cleanly blocked (400 CAT-003)
        jdbcClient.sql("""
                        INSERT INTO lessons (id, course_id, section_id, title, sort_order, status, created_by, created_at, updated_at, version)
                        VALUES (:id, :courseId, :sectionId, 'درس تجريبي', 0, 'DRAFT', :creator, now(), now(), 0)
                        """)
                .param("id", UUID.randomUUID())
                .param("courseId", courseA1)
                .param("sectionId", sec1)
                .param("creator", teacherA.id())
                .update();

        mockMvc.perform(post("/api/v1/teacher/courses/" + courseA1 + "/sections/" + sec1 + "/move")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new MoveSectionRequest(courseA2))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CAT-003"));

        // 7. Moving empty sec2 from courseA1 -> courseA2 (same teacher) succeeds and re-indexes courseA1 cleanly!
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseA1 + "/sections/" + sec2 + "/move")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new MoveSectionRequest(courseA2))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.courseId").value(courseA2.toString()))
                .andExpect(jsonPath("$.data.sortOrder").value(0));

        // Verify courseA1 remaining sections are contiguously [sec3(0), sec1(1)]
        mockMvc.perform(get("/api/v1/teacher/courses/" + courseA1 + "/sections")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(2)))
                .andExpect(jsonPath("$.data[0].id").value(sec3.toString()))
                .andExpect(jsonPath("$.data[0].sortOrder").value(0))
                .andExpect(jsonPath("$.data[1].id").value(sec1.toString()))
                .andExpect(jsonPath("$.data[1].sortOrder").value(1));
    }

    private void createSpace(String adminToken, UUID teacherId, String name, String slug, String subject) throws Exception {
        mockMvc.perform(post("/api/v1/admin/teachers")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                teacherId, name, slug, subject, null, 5000, 5))))
                .andExpect(status().isCreated());
    }

    private UUID createCourse(String teacherToken, String title, String slug) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/teacher/courses")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateCourseRequest(
                                title, slug, "وصف", CourseGradeLevel.SEC_3, null, 10000, "EGP"))))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode root = objectMapper.readTree(res.getResponse().getContentAsString());
        return UUID.fromString(root.at("/data/id").asText());
    }

    private UUID createSection(String teacherToken, UUID courseId, String title, Integer sortOrder) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/sections")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateSectionRequest(title, sortOrder))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/id").asText());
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
