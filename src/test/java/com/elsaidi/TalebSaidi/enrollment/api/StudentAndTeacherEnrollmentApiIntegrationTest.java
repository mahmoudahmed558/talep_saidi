package com.elsaidi.TalebSaidi.enrollment.api;

import com.elsaidi.TalebSaidi.catalog.api.CreateCourseRequest;
import com.elsaidi.TalebSaidi.catalog.domain.CourseGradeLevel;
import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.enrollment.domain.Enrollment;
import com.elsaidi.TalebSaidi.enrollment.domain.EnrollmentSource;
import com.elsaidi.TalebSaidi.enrollment.domain.EnrollmentStatus;
import com.elsaidi.TalebSaidi.enrollment.infrastructure.EnrollmentRepository;
import com.elsaidi.TalebSaidi.identity.api.LoginRequest;
import com.elsaidi.TalebSaidi.identity.api.UserAccountView;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.GradeLevel;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.teacherspace.api.CreateTeacherSpaceRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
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
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@EnabledIf("isPostgres18Available")
@DisplayName("Student & Teacher Enrollment Management API Integration Tests (ENR-001)")
class StudentAndTeacherEnrollmentApiIntegrationTest {

    private static Postgres18TestServer postgres;

    @Autowired private WebApplicationContext webApplicationContext;
    @Autowired private UserLifecycleService userLifecycleService;
    @Autowired private PasswordHashService passwordHashService;
    @Autowired private RateLimitStore rateLimitStore;
    @Autowired private EnrollmentRepository enrollmentRepository;
    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

    private static boolean fixtureReady = false;
    private static UUID teacherAId;
    private static String teacherAToken;

    private static UUID teacherBId;
    private static String teacherBToken;

    private static UUID student1Id;
    private static String student1Token;

    private static UUID student2Id;
    private static String student2Token;

    private static UUID courseAId;
    private static UUID courseBId;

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
            String pass = "Enroll#Test2026";
            String hash = passwordHashService.hash(pass);
            String runId = String.format(java.util.Locale.ROOT, "%06d", Math.abs(UUID.randomUUID().hashCode() % 900000) + 100000);

            // 1. Admin
            userLifecycleService.createAccount("010" + runId + "01", "enr-admin" + runId + "@test.com", hash, "Super Admin", UserRole.SUPER_ADMIN, true);
            String adminToken = loginAndGetToken("010" + runId + "01", pass);

            // 2. Teacher A & B
            UserAccountView ta = userLifecycleService.createAccount("010" + runId + "02", "enr-ta" + runId + "@test.com", hash, "الأستاذ عمرو", UserRole.TEACHER, true);
            teacherAId = ta.id();
            teacherAToken = loginAndGetToken("010" + runId + "02", pass);

            UserAccountView tb = userLifecycleService.createAccount("010" + runId + "03", "enr-tb" + runId + "@test.com", hash, "الأستاذ خالد", UserRole.TEACHER, true);
            teacherBId = tb.id();
            teacherBToken = loginAndGetToken("010" + runId + "03", pass);

            mockMvc.perform(post("/api/v1/admin/teachers")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                    teacherAId, "مستر عمرو كيمياء", "amr-chem-" + runId, "كيمياء", "نبذة", 5000, 10))))
                    .andExpect(status().isCreated());

            mockMvc.perform(post("/api/v1/admin/teachers")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                    teacherBId, "مستر خالد أحياء", "khaled-bio-" + runId, "أحياء", "نبذة", 5000, 10))))
                    .andExpect(status().isCreated());

            // 3. Students
            UserAccountView s1 = userLifecycleService.createStudentAccount("010" + runId + "04", "enr-s1" + runId + "@test.com", hash, "أحمد محمود", GradeLevel.SEC_3, "الجيزة", "01088881111", true);
            student1Id = s1.id();
            student1Token = loginAndGetToken("010" + runId + "04", pass);

            UserAccountView s2 = userLifecycleService.createStudentAccount("010" + runId + "05", "enr-s2" + runId + "@test.com", hash, "محمد علي", GradeLevel.SEC_3, "القاهرة", "01088882222", true);
            student2Id = s2.id();
            student2Token = loginAndGetToken("010" + runId + "05", pass);

            // 4. Courses for Teacher A & Teacher B
            MvcResult caRes = mockMvc.perform(post("/api/v1/teacher/courses")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateCourseRequest(
                                    "كيمياء عضوية متقدمة", "adv-org-chem", "كورس الكيمياء", CourseGradeLevel.SEC_3, "covers/ca.jpg", 20000, "EGP"))))
                    .andExpect(status().isCreated())
                    .andReturn();
            courseAId = UUID.fromString(objectMapper.readTree(caRes.getResponse().getContentAsString()).path("data").path("id").asText());

            MvcResult cbRes = mockMvc.perform(post("/api/v1/teacher/courses")
                            .header("Authorization", "Bearer " + teacherBToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateCourseRequest(
                                    "أحياء الوراثة والجينات", "genetics-bio", "كورس الأحياء", CourseGradeLevel.SEC_3, "covers/cb.jpg", 18000, "EGP"))))
                    .andExpect(status().isCreated())
                    .andReturn();
            courseBId = UUID.fromString(objectMapper.readTree(cbRes.getResponse().getContentAsString()).path("data").path("id").asText());

            // Publish Course A
            mockMvc.perform(post("/api/v1/teacher/courses/" + courseAId + "/submit").header("Authorization", "Bearer " + teacherAToken)).andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/teacher/courses/" + courseAId + "/approve").header("Authorization", "Bearer " + teacherAToken)).andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/teacher/courses/" + courseAId + "/publish").header("Authorization", "Bearer " + teacherAToken)).andExpect(status().isOk());

            // Publish Course B
            mockMvc.perform(post("/api/v1/teacher/courses/" + courseBId + "/submit").header("Authorization", "Bearer " + teacherBToken)).andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/teacher/courses/" + courseBId + "/approve").header("Authorization", "Bearer " + teacherBToken)).andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/teacher/courses/" + courseBId + "/publish").header("Authorization", "Bearer " + teacherBToken)).andExpect(status().isOk());

            // Seed Enrollment for Student 1 in Course A
            enrollmentRepository.saveAndFlush(Enrollment.createOpenEnded(student1Id, courseAId, EnrollmentSource.CODE));

            fixtureReady = true;
        }
    }

    @Nested
    @DisplayName("1. Student Enrollment Portal Endpoints (S-02)")
    class StudentPortalTests {

        @Test
        @DisplayName("Student: can list their enrolled courses enriched with metadata")
        void studentCanListEnrolledCourses() throws Exception {
            mockMvc.perform(get("/api/v1/student/enrollments")
                            .header("Authorization", "Bearer " + student1Token))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.length()").value(1))
                    .andExpect(jsonPath("$.data[0].courseId").value(courseAId.toString()))
                    .andExpect(jsonPath("$.data[0].courseTitle").value("كيمياء عضوية متقدمة"))
                    .andExpect(jsonPath("$.data[0].status").value("ACTIVE"))
                    .andExpect(jsonPath("$.data[0].active").value(true));
        }

        @Test
        @DisplayName("Student: can query specific course enrollment")
        void studentCanGetSingleCourseEnrollment() throws Exception {
            mockMvc.perform(get("/api/v1/student/courses/" + courseAId + "/enrollment")
                            .header("Authorization", "Bearer " + student1Token))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.courseId").value(courseAId.toString()))
                    .andExpect(jsonPath("$.data.active").value(true));
        }

        @Test
        @DisplayName("Student: querying enrollment for unenrolled course returns 403 BIZ-004")
        void studentUnenrolledCourseReturns403() throws Exception {
            mockMvc.perform(get("/api/v1/student/courses/" + courseBId + "/enrollment")
                            .header("Authorization", "Bearer " + student1Token))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("BIZ-004"));
        }
    }

    @Nested
    @TestMethodOrder(MethodOrderer.OrderAnnotation.class)
    @DisplayName("2. Teacher Enrollment Management & Cross-Tenant Isolation (TEN-003)")
    class TeacherEnrollmentManagementTests {

        @Test
        @Order(1)
        @DisplayName("Teacher A: can view enrolled students for their own course")
        void teacherCanViewOwnCourseEnrollments() throws Exception {
            mockMvc.perform(get("/api/v1/teacher/courses/" + courseAId + "/enrollments")
                            .header("Authorization", "Bearer " + teacherAToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.content[*].studentId", hasItem(student1Id.toString())))
                    .andExpect(jsonPath("$.data.content[*].studentFullName", hasItem("أحمد محمود")));
        }

        @Test
        @Order(2)
        @DisplayName("Teacher B: cannot view Teacher A's course enrollments (403 TENANT_ACCESS_DENIED)")
        void teacherCannotViewOtherTeacherCourseEnrollments() throws Exception {
            mockMvc.perform(get("/api/v1/teacher/courses/" + courseAId + "/enrollments")
                            .header("Authorization", "Bearer " + teacherBToken))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("SEC-003"));
        }

        @Test
        @Order(3)
        @DisplayName("Teacher A: can manually enroll Student 2, then suspend and reactivate")
        void teacherManualEnrollLifecycle() throws Exception {
            // Manual enroll (mandatory reason required per ENR-005)
            mockMvc.perform(post("/api/v1/teacher/courses/" + courseAId + "/enrollments/manual")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new ManualEnrollRequest(
                                    student2Id,
                                    Instant.now(),
                                    Instant.now().plus(60, ChronoUnit.DAYS),
                                    "دفع نقدي في سنتر أسيوط"))))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.data.studentId").value(student2Id.toString()))
                    .andExpect(jsonPath("$.data.source").value("MANUAL"))
                    .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                    .andExpect(jsonPath("$.data.statusReason").value("دفع نقدي في سنتر أسيوط"));

            // Suspend Student 2 (mandatory reason required per ENR-005)
            mockMvc.perform(patch("/api/v1/teacher/courses/" + courseAId + "/enrollments/students/" + student2Id + "/suspend")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new EnrollmentActionRequest("مراجعة مالية مؤقتة"))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.status").value("SUSPENDED"))
                    .andExpect(jsonPath("$.data.active").value(false));

            // Reactivate Student 2 (mandatory reason required per ENR-005)
            mockMvc.perform(patch("/api/v1/teacher/courses/" + courseAId + "/enrollments/students/" + student2Id + "/reactivate")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new EnrollmentActionRequest("تم تأكيد السداد"))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                    .andExpect(jsonPath("$.data.active").value(true));
        }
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
