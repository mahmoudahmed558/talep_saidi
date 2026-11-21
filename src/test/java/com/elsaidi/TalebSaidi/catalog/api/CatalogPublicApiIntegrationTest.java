package com.elsaidi.TalebSaidi.catalog.api;

import com.elsaidi.TalebSaidi.catalog.domain.CourseGradeLevel;
import com.elsaidi.TalebSaidi.catalog.infrastructure.CourseRepository;
import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.identity.api.LoginRequest;
import com.elsaidi.TalebSaidi.identity.api.UserAccountView;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.teacherspace.api.CreateTeacherSpaceRequest;
import com.elsaidi.TalebSaidi.teacherspace.application.TeacherSpaceService;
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

import java.time.Instant;
import java.util.List;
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
@DisplayName("Catalog Public Search & Filters API Integration Tests (CAT-005)")
class CatalogPublicApiIntegrationTest {

    private static Postgres18TestServer postgres;

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private UserLifecycleService userLifecycleService;

    @Autowired
    private PasswordHashService passwordHashService;

    @Autowired
    private RateLimitStore rateLimitStore;

    @Autowired
    private CourseRepository courseRepository;

    @Autowired
    private TeacherSpaceService teacherSpaceService;

    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper();

    private static boolean fixtureReady = false;
    private static UUID teacherPhysId;
    private static UUID teacherChemId;
    private static UUID teacherSuspendedId;
    private static String teacherPhysToken;
    private static String teacherChemToken;
    private static String teacherSuspendedToken;

    private static UUID coursePhysPublishedId;
    private static UUID coursePhysDraftId;
    private static UUID coursePhysArchivedId;
    private static UUID courseChemPublishedId;
    private static UUID courseSuspendedPublishedId;

    private static UUID pathPhysPublishedId;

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
            String pass = "Secret#2026Pub";
            String hash = passwordHashService.hash(pass);

            userLifecycleService.createAccount("01088110001", "pub-admin@test.com", hash, "SuperAdmin", UserRole.SUPER_ADMIN, true);
            String adminToken = loginAndGetToken("01088110001", pass);

            UserAccountView tp = userLifecycleService.createAccount("01088110002", "pub-tp@test.com", hash, "أستاذ حسام فيزياء", UserRole.TEACHER, true);
            teacherPhysId = tp.id();
            teacherPhysToken = loginAndGetToken("01088110002", pass);

            UserAccountView tc = userLifecycleService.createAccount("01088110003", "pub-tc@test.com", hash, "أستاذ خالد كيمياء", UserRole.TEACHER, true);
            teacherChemId = tc.id();
            teacherChemToken = loginAndGetToken("01088110003", pass);

            UserAccountView ts = userLifecycleService.createAccount("01088110004", "pub-ts@test.com", hash, "أستاذ موقوف", UserRole.TEACHER, true);
            teacherSuspendedId = ts.id();
            teacherSuspendedToken = loginAndGetToken("01088110004", pass);

            // Provision spaces
            mockMvc.perform(post("/api/v1/admin/teachers")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                    teacherPhysId, "أستاذ حسام", "hossam-physics", "فيزياء", "خبير الفيزياء للثانوية العامة", 10000, 5))))
                    .andExpect(status().isCreated());

            mockMvc.perform(post("/api/v1/admin/teachers")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                    teacherChemId, "أستاذ خالد", "khaled-chemistry", "كيمياء", "خبير الكيمياء للثانوية", 10000, 5))))
                    .andExpect(status().isCreated());

            mockMvc.perform(post("/api/v1/admin/teachers")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                    teacherSuspendedId, "أستاذ ملغي", "suspended-teacher", "أحياء", "نبذة", 10000, 5))))
                    .andExpect(status().isCreated());

            // 1. Teacher Physics courses:
            // - Published Course 1 (SEC_3, price 15000 = 150 EGP, title 'فيزياء الميكانيكا للصف الثالث')
            coursePhysPublishedId = createCourse(teacherPhysToken, "فيزياء الميكانيكا للصف الثالث", "mechanics-sec3", CourseGradeLevel.SEC_3, 15000);
            publishCourseInDb(coursePhysPublishedId, teacherPhysId);

            // Add 2 sections to Published Course 1: one visible, one hidden
            MvcResult s1Res = mockMvc.perform(post("/api/v1/teacher/courses/" + coursePhysPublishedId + "/sections")
                            .header("Authorization", "Bearer " + teacherPhysToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"title\":\"الفصل الأول: الحركة الدائرية\"}"))
                    .andExpect(status().isCreated())
                    .andReturn();
            UUID s1Id = UUID.fromString(objectMapper.readTree(s1Res.getResponse().getContentAsString()).at("/data/id").asText());

            MvcResult s2Res = mockMvc.perform(post("/api/v1/teacher/courses/" + coursePhysPublishedId + "/sections")
                            .header("Authorization", "Bearer " + teacherPhysToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"title\":\"الفصل الثاني: مسودة قيد الإعداد\"}"))
                    .andExpect(status().isCreated())
                    .andReturn();
            UUID s2Id = UUID.fromString(objectMapper.readTree(s2Res.getResponse().getContentAsString()).at("/data/id").asText());

            // Hide section 2
            mockMvc.perform(patch("/api/v1/teacher/courses/" + coursePhysPublishedId + "/sections/" + s2Id + "/hide")
                            .header("Authorization", "Bearer " + teacherPhysToken))
                    .andExpect(status().isOk());

            // - Draft Course 2
            coursePhysDraftId = createCourse(teacherPhysToken, "فيزياء الكهربية مسودة", "electricity-draft", CourseGradeLevel.SEC_3, 12000);

            // - Archived Course 3
            coursePhysArchivedId = createCourse(teacherPhysToken, "فيزياء قديمة مؤرشفة", "old-physics-archived", CourseGradeLevel.SEC_2, 8000);
            mockMvc.perform(patch("/api/v1/teacher/courses/" + coursePhysArchivedId + "/archive")
                            .header("Authorization", "Bearer " + teacherPhysToken))
                    .andExpect(status().isOk());

            // 2. Teacher Chemistry course:
            // - Published Course 4 (SEC_1, price 20000 = 200 EGP, title 'كيمياء العناصر الانتقالية')
            courseChemPublishedId = createCourse(teacherChemToken, "كيمياء العناصر الانتقالية", "chem-sec1", CourseGradeLevel.SEC_1, 20000);
            publishCourseInDb(courseChemPublishedId, teacherChemId);

            // 3. Suspended Teacher course (PUBLISHED status, but teacher space suspended)
            courseSuspendedPublishedId = createCourse(teacherSuspendedToken, "أحياء الخلية المنشورة", "bio-cell", CourseGradeLevel.SEC_1, 10000);
            publishCourseInDb(courseSuspendedPublishedId, teacherSuspendedId);
            // Suspend teacher space
            mockMvc.perform(patch("/api/v1/admin/teachers/" + teacherSuspendedId + "/suspend")
                            .header("Authorization", "Bearer " + adminToken))
                    .andExpect(status().isOk());

            // 4. Learning Path for Teacher Physics
            MvcResult lpRes = mockMvc.perform(post("/api/v1/teacher/learning-paths")
                            .header("Authorization", "Bearer " + teacherPhysToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"title\":\"مسار الثانوية العامة فيزياء\",\"description\":\"مسار شامل لفيزياء 3 ثانوي\"}"))
                    .andExpect(status().isCreated())
                    .andReturn();
            pathPhysPublishedId = UUID.fromString(objectMapper.readTree(lpRes.getResponse().getContentAsString()).at("/data/id").asText());

            mockMvc.perform(put("/api/v1/teacher/learning-paths/" + pathPhysPublishedId + "/courses")
                            .header("Authorization", "Bearer " + teacherPhysToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new SetLearningPathCoursesRequest(List.of(coursePhysPublishedId)))))
                    .andExpect(status().isOk());

            mockMvc.perform(post("/api/v1/teacher/learning-paths/" + pathPhysPublishedId + "/submit")
                            .header("Authorization", "Bearer " + teacherPhysToken))
                    .andExpect(status().isOk());

            mockMvc.perform(post("/api/v1/teacher/learning-paths/" + pathPhysPublishedId + "/approve")
                            .header("Authorization", "Bearer " + teacherPhysToken))
                    .andExpect(status().isOk());

            mockMvc.perform(patch("/api/v1/teacher/learning-paths/" + pathPhysPublishedId + "/publish")
                            .header("Authorization", "Bearer " + teacherPhysToken))
                    .andExpect(status().isOk());

            fixtureReady = true;
        }
    }

    private void publishCourseInDb(UUID courseId, UUID teacherId) {
        var course = courseRepository.findById(courseId).orElseThrow();
        Instant now = Instant.now();
        course.submitForReview(teacherId, "seed submit", now);
        course.approve(teacherId, true, "seed approve", now);
        course.publish(teacherId, true, now);
        courseRepository.saveAndFlush(course);
    }

    private String loginAndGetToken(String phone, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(phone, password, "fp-pub", "Device"))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/accessToken/accessToken").asText();
    }

    private UUID createCourse(String token, String title, String slug, CourseGradeLevel gradeLevel, int priceMinor) throws Exception {
        CreateCourseRequest req = new CreateCourseRequest(title, slug, "وصف", gradeLevel, null, priceMinor, "EGP");
        MvcResult res = mockMvc.perform(post("/api/v1/teacher/courses")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/id").asText());
    }

    @Test
    @DisplayName("CAT-005 Public Search: Unauthenticated visitor sees ONLY published courses of active teachers")
    void publicCatalogFiltersAndExclusions() throws Exception {
        // 1. No Authorization header -> visitor can access public catalog
        // Expected: Course 1 (Physics Published) and Course 4 (Chem Published).
        // Draft (Course 2), Archived (Course 3), and Suspended Teacher (Course 5) MUST NOT APPEAR!
        MvcResult resAll = mockMvc.perform(get("/api/v1/courses"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(2))
                .andReturn();

        String bodyAll = resAll.getResponse().getContentAsString();
        assertThat(bodyAll).contains(coursePhysPublishedId.toString());
        assertThat(bodyAll).contains(courseChemPublishedId.toString());
        assertThat(bodyAll).doesNotContain(coursePhysDraftId.toString());
        assertThat(bodyAll).doesNotContain(coursePhysArchivedId.toString());
        assertThat(bodyAll).doesNotContain(courseSuspendedPublishedId.toString());

        // 2. Filter by GradeLevel (SEC_3) -> only Physics course returned
        mockMvc.perform(get("/api/v1/courses").param("gradeLevel", "SEC_3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(1))
                .andExpect(jsonPath("$.data.content[0].id").value(coursePhysPublishedId.toString()))
                .andExpect(jsonPath("$.data.content[0].gradeLevel").value("SEC_3"));

        // 3. Filter by GradeLevel (SEC_1) -> only Chemistry course returned
        mockMvc.perform(get("/api/v1/courses").param("gradeLevel", "SEC_1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(1))
                .andExpect(jsonPath("$.data.content[0].id").value(courseChemPublishedId.toString()));

        // 4. Filter by Subject (كيمياء) -> only Chemistry course returned
        mockMvc.perform(get("/api/v1/courses").param("subject", "كيمياء"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(1))
                .andExpect(jsonPath("$.data.content[0].subject").value("كيمياء"));

        // 5. Filter by TeacherId -> only Teacher Physics courses returned
        mockMvc.perform(get("/api/v1/courses").param("teacherId", teacherPhysId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(1))
                .andExpect(jsonPath("$.data.content[0].teacherId").value(teacherPhysId.toString()));

        // 6. Search Query (ميكانيكا)
        mockMvc.perform(get("/api/v1/courses").param("query", "ميكانيكا"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(1))
                .andExpect(jsonPath("$.data.content[0].title").value("فيزياء الميكانيكا للصف الثالث"));

        // 7. Sort by Price ASC -> Physics (150 EGP) then Chem (200 EGP)
        mockMvc.perform(get("/api/v1/courses").param("sortBy", "price").param("sortDir", "asc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].priceMinor").value(15000))
                .andExpect(jsonPath("$.data.content[1].priceMinor").value(20000));

        // Sort by Price DESC -> Chem (200 EGP) then Physics (150 EGP)
        mockMvc.perform(get("/api/v1/courses").param("sortBy", "price").param("sortDir", "desc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].priceMinor").value(20000))
                .andExpect(jsonPath("$.data.content[1].priceMinor").value(15000));
    }

    @Test
    @DisplayName("CAT-005 Course Details: Shows course + visible sections only; hidden sections omitted; draft/archived returns 404")
    void publicCourseDetailsSyllabus() throws Exception {
        // 1. Published Course: returns details with ONLY the visible section
        mockMvc.perform(get("/api/v1/courses/" + coursePhysPublishedId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.title").value("فيزياء الميكانيكا للصف الثالث"))
                .andExpect(jsonPath("$.data.teacherName").value("أستاذ حسام"))
                .andExpect(jsonPath("$.data.priceFormatted").value("150.00 EGP"))
                .andExpect(jsonPath("$.data.sections.length()").value(1))
                .andExpect(jsonPath("$.data.sections[0].title").value("الفصل الأول: الحركة الدائرية"));

        // 2. Draft Course: returns 404 (not publicly visible)
        mockMvc.perform(get("/api/v1/courses/" + coursePhysDraftId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CAT-001"));

        // 3. Archived Course: returns 404 (not publicly visible)
        mockMvc.perform(get("/api/v1/courses/" + coursePhysArchivedId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CAT-001"));

        // 4. Suspended Teacher's Course: returns 404
        mockMvc.perform(get("/api/v1/courses/" + courseSuspendedPublishedId))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("CAT-004 Public Learning Paths: Returns published learning path and its sequenced courses")
    void publicLearningPathView() throws Exception {
        // 1. List published paths
        mockMvc.perform(get("/api/v1/learning-paths"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(1))
                .andExpect(jsonPath("$.data.content[0].title").value("مسار الثانوية العامة فيزياء"))
                .andExpect(jsonPath("$.data.content[0].coursesCount").value(1));

        // 2. View details of published path
        mockMvc.perform(get("/api/v1/learning-paths/" + pathPhysPublishedId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.title").value("مسار الثانوية العامة فيزياء"))
                .andExpect(jsonPath("$.data.courses.length()").value(1))
                .andExpect(jsonPath("$.data.courses[0].id").value(coursePhysPublishedId.toString()))
                .andExpect(jsonPath("$.data.courses[0].title").value("فيزياء الميكانيكا للصف الثالث"));
    }
}
