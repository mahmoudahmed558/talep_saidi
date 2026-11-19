package com.elsaidi.TalebSaidi.identity.api;

import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.GradeLevel;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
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
import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@EnabledIf("isPostgres18Available")
class RbacAuthorizationMatrixIntegrationTest {

    private static Postgres18TestServer postgres;

    @Autowired private WebApplicationContext webApplicationContext;
    @Autowired private UserLifecycleService userLifecycleService;
    @Autowired private PasswordHashService passwordHashService;
    @Autowired private RateLimitStore rateLimitStore;

    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private static final Map<UserRole, String> tokensByRole = new EnumMap<>(UserRole.class);
    private static UUID targetStudentId;

    static boolean isPostgres18Available() {
        return Postgres18TestServer.isAvailable();
    }

    @BeforeAll
    static void startPostgres() {
        tokensByRole.clear();
        targetStudentId = null;
        postgres = Postgres18TestServer.start();
    }

    @AfterAll
    static void stopPostgres() {
        tokensByRole.clear();
        targetStudentId = null;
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

        if (tokensByRole.isEmpty()) {
            String pass = "RbacPass#2026";
            String hash = passwordHashService.hash(pass);
            int idx = 10;
            for (UserRole role : UserRole.values()) {
                String phone = "010123411" + (idx++);
                UserAccountView account;
                if (role == UserRole.STUDENT) {
                    account = userLifecycleService.createStudentAccount(
                            phone, null, hash, "User " + role.name(),
                            GradeLevel.SEC_3, "أسيوط", null, true);
                } else {
                    account = userLifecycleService.createPendingAccount(phone, null, hash, "User " + role.name(), role);
                    userLifecycleService.activateAccount(account.id(), Instant.now());
                }
                tokensByRole.put(role, loginAndGetAccessToken(phone, pass));
            }
            UserAccountView target = userLifecycleService.createStudentAccount(
                    "01012341199", null, hash, "طالب مستهدف للإدارة",
                    GradeLevel.SEC_2, "سوهاج", null, true);
            targetStudentId = target.id();
        }
    }

    private String loginAndGetAccessToken(String phone, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(phone, password))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString())
                .at("/data/accessToken/accessToken").asText();
    }

    @Test
    @DisplayName("ID-011: Unauthenticated requests to all protected endpoints are rejected with 401 SEC-001")
    void unauthenticatedRequestsRejectedWith401() throws Exception {
        mockMvc.perform(get("/api/v1/auth/me")).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("SEC-001"));
        mockMvc.perform(post("/api/v1/admin/users/" + targetStudentId + "/suspend")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/support/users/" + targetStudentId)).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/teacher/me")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/teacher/owner-profile")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/student/profile/me")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("ID-011: Authorization matrix for /api/v1/admin/** enforces strict SUPER_ADMIN separation from SUPPORT and all other roles")
    void adminEndpointsRestrictedStrictlyToSuperAdmin() throws Exception {
        // SUPER_ADMIN allowed to suspend and reactivate
        mockMvc.perform(post("/api/v1/admin/users/" + targetStudentId + "/suspend")
                        .header("Authorization", "Bearer " + tokensByRole.get(UserRole.SUPER_ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SUSPENDED"));

        mockMvc.perform(post("/api/v1/admin/users/" + targetStudentId + "/reactivate")
                        .header("Authorization", "Bearer " + tokensByRole.get(UserRole.SUPER_ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));

        // SUPPORT, TEACHER, MODERATOR, STUDENT, PARENT -> ALL strictly 403 Forbidden!
        for (UserRole forbiddenRole : new UserRole[]{
                UserRole.SUPPORT, UserRole.TEACHER, UserRole.MODERATOR, UserRole.STUDENT, UserRole.PARENT}) {
            mockMvc.perform(post("/api/v1/admin/users/" + targetStudentId + "/suspend")
                            .header("Authorization", "Bearer " + tokensByRole.get(forbiddenRole)))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("SEC-002"));
        }
    }

    @Test
    @DisplayName("ID-011: Authorization matrix for /api/v1/support/** allows SUPER_ADMIN & SUPPORT only")
    void supportEndpointsAllowSuperAdminAndSupportOnly() throws Exception {
        for (UserRole allowedRole : new UserRole[]{UserRole.SUPER_ADMIN, UserRole.SUPPORT}) {
            mockMvc.perform(get("/api/v1/support/users/" + targetStudentId)
                            .header("Authorization", "Bearer " + tokensByRole.get(allowedRole)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.id").value(targetStudentId.toString()));
        }

        for (UserRole forbiddenRole : new UserRole[]{UserRole.TEACHER, UserRole.MODERATOR, UserRole.STUDENT, UserRole.PARENT}) {
            mockMvc.perform(get("/api/v1/support/users/" + targetStudentId)
                            .header("Authorization", "Bearer " + tokensByRole.get(forbiddenRole)))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("SEC-002"));
        }
    }

    @Test
    @DisplayName("ID-011: Authorization matrix for /api/v1/teacher/** enforces TEACHER/MODERATOR scope and separates TEACHER-only actions")
    void teacherEndpointsEnforceTeacherAndModeratorSeparation() throws Exception {
        // /teacher/me allows TEACHER and MODERATOR
        for (UserRole allowed : new UserRole[]{UserRole.TEACHER, UserRole.MODERATOR}) {
            mockMvc.perform(get("/api/v1/teacher/me")
                            .header("Authorization", "Bearer " + tokensByRole.get(allowed)))
                    .andExpect(status().isOk());
        }
        for (UserRole forbidden : new UserRole[]{UserRole.SUPER_ADMIN, UserRole.SUPPORT, UserRole.STUDENT, UserRole.PARENT}) {
            mockMvc.perform(get("/api/v1/teacher/me")
                            .header("Authorization", "Bearer " + tokensByRole.get(forbidden)))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("SEC-002"));
        }

        // /teacher/owner-profile allows TEACHER ONLY; MODERATOR is strictly 403 Forbidden!
        mockMvc.perform(get("/api/v1/teacher/owner-profile")
                        .header("Authorization", "Bearer " + tokensByRole.get(UserRole.TEACHER)))
                .andExpect(status().isOk());

        for (UserRole forbidden : new UserRole[]{
                UserRole.MODERATOR, UserRole.SUPER_ADMIN, UserRole.SUPPORT, UserRole.STUDENT, UserRole.PARENT}) {
            mockMvc.perform(get("/api/v1/teacher/owner-profile")
                            .header("Authorization", "Bearer " + tokensByRole.get(forbidden)))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("SEC-002"));
        }
    }

    @Test
    @DisplayName("ID-011: Authorization matrix for /api/v1/student/** allows STUDENT only and /api/v1/auth/me allows all authenticated roles")
    void studentEndpointsRestrictedToStudentAndMeAllowsAllRoles() throws Exception {
        // /student/profile/me -> STUDENT only
        mockMvc.perform(get("/api/v1/student/profile/me")
                        .header("Authorization", "Bearer " + tokensByRole.get(UserRole.STUDENT)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.role").value("STUDENT"));

        for (UserRole forbidden : new UserRole[]{
                UserRole.SUPER_ADMIN, UserRole.SUPPORT, UserRole.TEACHER, UserRole.MODERATOR, UserRole.PARENT}) {
            mockMvc.perform(get("/api/v1/student/profile/me")
                            .header("Authorization", "Bearer " + tokensByRole.get(forbidden)))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("SEC-002"));
        }

        // /auth/me -> ALL authenticated roles
        for (UserRole role : UserRole.values()) {
            mockMvc.perform(get("/api/v1/auth/me")
                            .header("Authorization", "Bearer " + tokensByRole.get(role)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.role").value(role.name()));
        }
    }
}
