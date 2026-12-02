package com.elsaidi.TalebSaidi.teacherspace.api;

import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.identity.api.LoginRequest;
import com.elsaidi.TalebSaidi.identity.api.UserAccountView;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.GradeLevel;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.teacherspace.domain.StaffStatus;
import com.elsaidi.TalebSaidi.teacherspace.domain.TeacherStatus;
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

import java.util.UUID;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@EnabledIf("isPostgres18Available")
class TeacherSpaceApiIntegrationTest {

    private static Postgres18TestServer postgres;

    @Autowired private WebApplicationContext webApplicationContext;
    @Autowired private UserLifecycleService userLifecycleService;
    @Autowired private PasswordHashService passwordHashService;
    @Autowired private RateLimitStore rateLimitStore;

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
    @DisplayName("TEN-001: Admin creates, activates, suspends teacher space and sets limits")
    void adminTeacherSpaceLifecycle_success() throws Exception {
        String defaultPass = "Secret#Pass123";
        String hash = passwordHashService.hash(defaultPass);

        // 1. Create SuperAdmin and Teacher users
        String adminPhone = "01099881101";
        userLifecycleService.createAccount(adminPhone, "admin1@test.com", hash, "مدير النظام", UserRole.SUPER_ADMIN, true);
        String adminToken = loginAndGetToken(adminPhone, defaultPass);

        String teacherPhone = "01099881102";
        UserAccountView teacherAccount = userLifecycleService.createAccount(
                teacherPhone, "teacher1@test.com", hash, "أستاذ حسام فيزياء", UserRole.TEACHER, true);
        String teacherToken = loginAndGetToken(teacherPhone, defaultPass);

        // 2. Admin establishes teacher space (POST /api/v1/admin/teachers)
        CreateTeacherSpaceRequest createReq = new CreateTeacherSpaceRequest(
                teacherAccount.id(),
                "أ. حسام خليل",
                "hossam-physics",
                "فيزياء",
                "أستاذ الفيزياء للثانوية العامة بمحافظة قنا",
                15000,
                8
        );

        mockMvc.perform(post("/api/v1/admin/teachers")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createReq)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.userId").value(teacherAccount.id().toString()))
                .andExpect(jsonPath("$.data.slug").value("hossam-physics"))
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.maxStudents").value(15000))
                .andExpect(jsonPath("$.data.maxStaff").value(8));

        // 3. Duplicate slug fails with 409 CONFLICT (TEN-002)
        String otherTeacherPhone = "01099881103";
        UserAccountView otherTeacher = userLifecycleService.createAccount(
                otherTeacherPhone, "other@test.com", hash, "مدرس آخر", UserRole.TEACHER, true);

        CreateTeacherSpaceRequest dupSlugReq = new CreateTeacherSpaceRequest(
                otherTeacher.id(), "أستاذ آخر", "hossam-physics", "كيمياء", null, 1000, 2);

        mockMvc.perform(post("/api/v1/admin/teachers")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(dupSlugReq)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TEN-002"));

        // 4. Admin suspends teacher space (PATCH /api/v1/admin/teachers/{id}/suspend)
        mockMvc.perform(patch("/api/v1/admin/teachers/" + teacherAccount.id() + "/suspend")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SUSPENDED"));

        // 5. Admin activates teacher space (PATCH /api/v1/admin/teachers/{id}/activate)
        mockMvc.perform(patch("/api/v1/admin/teachers/" + teacherAccount.id() + "/activate")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));
        // Suspension revoked previous active session; teacher establishes a fresh session after reactivation
        teacherToken = loginAndGetToken(teacherPhone, defaultPass);

        // 6. Admin updates limits (PATCH /api/v1/admin/teachers/{id}/limits)
        UpdateTeacherLimitsRequest limitsReq = new UpdateTeacherLimitsRequest(25000, 12);
        mockMvc.perform(patch("/api/v1/admin/teachers/" + teacherAccount.id() + "/limits")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(limitsReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.maxStudents").value(25000))
                .andExpect(jsonPath("$.data.maxStaff").value(12));

        // 7. Teacher views own profile (GET /api/v1/teacher/profile)
        mockMvc.perform(get("/api/v1/teacher/profile")
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.displayName").value("أ. حسام خليل"))
                .andExpect(jsonPath("$.data.maxStudents").value(25000));

        // 8. Teacher updates own profile (PUT /api/v1/teacher/profile)
        UpdateTeacherProfileRequest updateProfileReq = new UpdateTeacherProfileRequest(
                "أ. حسام خليل - كبير معلمين", "فيزياء لغات وعربي", "نبذة مطورة 2026");

        mockMvc.perform(put("/api/v1/teacher/profile")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateProfileReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.displayName").value("أ. حسام خليل - كبير معلمين"))
                .andExpect(jsonPath("$.data.subject").value("فيزياء لغات وعربي"));

        // 9. Public viewing by slug (GET /api/v1/teachers/slug/{slug}) without token
        mockMvc.perform(get("/api/v1/teachers/slug/hossam-physics"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.displayName").value("أ. حسام خليل - كبير معلمين"))
                .andExpect(jsonPath("$.data.slug").value("hossam-physics"))
                .andExpect(jsonPath("$.data.subject").value("فيزياء لغات وعربي"));
    }

    @Test
    @DisplayName("TEN-002: Assistant strictly bound to 1 teacher only; conflict on 2nd teacher assignment")
    void assistantSingleTeacherBinding_successAndConflict() throws Exception {
        String defaultPass = "Secret#Pass123";
        String hash = passwordHashService.hash(defaultPass);

        // 1. Setup SuperAdmin, Teacher A, Teacher B, and Assistant (MODERATOR)
        String adminPhone = "01088771101";
        userLifecycleService.createAccount(adminPhone, "admin2@test.com", hash, "سوبر أدمن", UserRole.SUPER_ADMIN, true);
        String adminToken = loginAndGetToken(adminPhone, defaultPass);

        String teacherAPhone = "01088771102";
        UserAccountView teacherA = userLifecycleService.createAccount(
                teacherAPhone, "teacherA@test.com", hash, "أستاذ أ", UserRole.TEACHER, true);
        String teacherAToken = loginAndGetToken(teacherAPhone, defaultPass);

        String teacherBPhone = "01088771103";
        UserAccountView teacherB = userLifecycleService.createAccount(
                teacherBPhone, "teacherB@test.com", hash, "أستاذ ب", UserRole.TEACHER, true);
        String teacherBToken = loginAndGetToken(teacherBPhone, defaultPass);

        // Provision spaces for Teacher A (maxStaff=1) and Teacher B (maxStaff=5)
        mockMvc.perform(post("/api/v1/admin/teachers")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                teacherA.id(), "أستاذ أ", "teacher-a", "لغة عربية", null, 5000, 1))))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/admin/teachers")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                teacherB.id(), "أستاذ ب", "teacher-b", "تاريخ", null, 5000, 5))))
                .andExpect(status().isCreated());

        // Create Assistant (MODERATOR)
        String modPhone = "01088771104";
        UserAccountView moderator = userLifecycleService.createAccount(
                modPhone, "mod1@test.com", hash, "المساعد أحمد", UserRole.MODERATOR, true);

        // Create a Student user (to test role validation)
        String studentPhone = "01088771105";
        UserAccountView student = userLifecycleService.createStudentAccount(
                studentPhone, null, hash, "طالب تجريبي", GradeLevel.SEC_1, "سوهاج", null, true);

        // 2. Attempting to add a STUDENT as assistant fails with 400 BAD_REQUEST (TEN-006)
        mockMvc.perform(post("/api/v1/teacher/staff")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AddStaffRequest(student.id()))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("TEN-006"));

        // 3. Teacher A adds Moderator as assistant -> 201 CREATED
        mockMvc.perform(post("/api/v1/teacher/staff")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AddStaffRequest(moderator.id()))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.teacherId").value(teacherA.id().toString()))
                .andExpect(jsonPath("$.data.staffUserId").value(moderator.id().toString()))
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));

        // 4. Teacher B attempts to add the SAME assistant -> fails with 409 CONFLICT (TEN-003)
        mockMvc.perform(post("/api/v1/teacher/staff")
                        .header("Authorization", "Bearer " + teacherBToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AddStaffRequest(moderator.id()))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TEN-003"));

        // 5. Teacher A has maxStaff=1; attempting to add another assistant fails with 409 STAFF_LIMIT_EXCEEDED (TEN-004)
        String mod2Phone = "01088771106";
        UserAccountView moderator2 = userLifecycleService.createAccount(
                mod2Phone, "mod2@test.com", hash, "مساعد ثان", UserRole.MODERATOR, true);

        mockMvc.perform(post("/api/v1/teacher/staff")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AddStaffRequest(moderator2.id()))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TEN-004"));

        // 6. Teacher A lists staff members (GET /api/v1/teacher/staff)
        mockMvc.perform(get("/api/v1/teacher/staff")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].staffUserId").value(moderator.id().toString()));

        // 7. Teacher A disables the assistant (PATCH /api/v1/teacher/staff/{staffUserId}/disable)
        mockMvc.perform(patch("/api/v1/teacher/staff/" + moderator.id() + "/disable")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SUSPENDED"));

        // 8. Teacher A re-enables the assistant (PATCH /api/v1/teacher/staff/{staffUserId}/enable)
        mockMvc.perform(patch("/api/v1/teacher/staff/" + moderator.id() + "/enable")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));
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
