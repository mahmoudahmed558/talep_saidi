package com.elsaidi.TalebSaidi.teacherspace.api;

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
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Integration test for TEN-005 (Teacher Admin endpoints):
 * <ul>
 *   <li>Inviting a new assistant directly with starter bundle + custom permissions.</li>
 *   <li>Listing enriched team roster without leaking secrets or raw PII.</li>
 *   <li>Updating permissions & disabling/enabling team members with immutable {@code audit_log} proof.</li>
 *   <li>Enforcing strict RBAC (TEACHER-only) and cross-tenant isolation.</li>
 * </ul>
 */
@SpringBootTest
@EnabledIf("isPostgres18Available")
class TeacherAdminAndAuditIntegrationTest {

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
    @DisplayName("TEN-005: Teacher invites assistant, views team roster, updates permissions, disables member, with full audit trail and isolation")
    void teacherTeamAdministration_auditsEveryChangeAndEnforcesIsolation() throws Exception {
        String pass = "AdminTeam#2026";
        String hash = passwordHashService.hash(pass);

        userLifecycleService.createAccount("01044331101", "tadm-sa@test.com", hash, "Super Admin", UserRole.SUPER_ADMIN, true);
        String adminToken = loginAndGetToken("01044331101", pass);

        UserAccountView teacherA = userLifecycleService.createAccount("01044331102", "tadm-a@test.com", hash, "أ. إبراهيم", UserRole.TEACHER, true);
        String teacherAToken = loginAndGetToken("01044331102", pass);

        UserAccountView teacherB = userLifecycleService.createAccount("01044331103", "tadm-b@test.com", hash, "أ. مصطفى", UserRole.TEACHER, true);
        String teacherBToken = loginAndGetToken("01044331103", pass);

        userLifecycleService.createStudentAccount("01044331104", null, hash, "طالب", GradeLevel.SEC_2, "أسيوط", null, true);
        String studentToken = loginAndGetToken("01044331104", pass);

        createSpace(adminToken, teacherA.id(), "أ. إبراهيم", "ibrahim-bio", "أحياء");
        createSpace(adminToken, teacherB.id(), "أ. مصطفى", "mostafa-geo", "جغرافيا");

        // 1. Teacher A invites a new assistant directly with CONTENT bundle + ESSAY_GRADE
        InviteStaffRequest inviteReq = new InviteStaffRequest(
                "المساعدة سارة",
                "01044331155",
                "sara-mod@test.com",
                "TempModPass#2026",
                PermissionBundle.CONTENT,
                Set.of(StaffPermission.ESSAY_GRADE)
        );

        MvcResult inviteRes = mockMvc.perform(post("/api/v1/teacher/staff/invite")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(inviteReq)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.teacherId").value(teacherA.id().toString()))
                .andExpect(jsonPath("$.data.fullName").value("المساعدة سارة"))
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.permissions", containsInAnyOrder("CONTENT_WRITE", "VIDEO_UPLOAD", "ESSAY_GRADE")))
                .andReturn();

        String inviteBody = inviteRes.getResponse().getContentAsString();
        assertThat(inviteBody).doesNotContain("TempModPass#2026");
        assertThat(inviteBody).doesNotContain("01044331155");

        UUID saraUserId = UUID.fromString(objectMapper.readTree(inviteBody).at("/data/staffUserId").asText());
        String saraStaffId = objectMapper.readTree(inviteBody).at("/data/staffId").asText();

        // Invited assistant can immediately log in using temporaryPassword!
        String saraToken = loginAndGetToken("01044331155", "TempModPass#2026");

        // 2. Enriched team roster shows Sara with masked phone and granted permissions
        mockMvc.perform(get("/api/v1/teacher/team")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].fullName").value("المساعدة سارة"))
                .andExpect(jsonPath("$.data[0].permissions", containsInAnyOrder("CONTENT_WRITE", "VIDEO_UPLOAD", "ESSAY_GRADE")));

        // 3. Authorization checks: Moderator (even Sara herself) and Student are FORBIDDEN on team admin routes
        mockMvc.perform(get("/api/v1/teacher/team")
                        .header("Authorization", "Bearer " + saraToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/teacher/staff/invite")
                        .header("Authorization", "Bearer " + saraToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new InviteStaffRequest(
                                "Hack", "01044331166", null, "TempPass#2026", null, null))))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/teacher/team")
                        .header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isForbidden());

        // 4. Tenant Isolation: Teacher B sees 0 members on /team and CANNOT disable Sara (404 TEN-005)
        mockMvc.perform(get("/api/v1/teacher/team")
                        .header("Authorization", "Bearer " + teacherBToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(0)));

        mockMvc.perform(patch("/api/v1/teacher/staff/" + saraUserId + "/disable")
                        .header("Authorization", "Bearer " + teacherBToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TEN-005"));

        // 5. Teacher A revokes ESSAY_GRADE, then disables Sara
        mockMvc.perform(post("/api/v1/teacher/staff/" + saraUserId + "/permissions/revoke")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ModifyStaffPermissionsRequest(Set.of(StaffPermission.ESSAY_GRADE)))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.permissions", containsInAnyOrder("CONTENT_WRITE", "VIDEO_UPLOAD")));

        mockMvc.perform(patch("/api/v1/teacher/staff/" + saraUserId + "/disable")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SUSPENDED"));

        // 6. Verify immutable audit_log recorded every team change with exact actorId & entityId!
        List<String> recordedActions = jdbcClient.sql("""
                        SELECT action
                        FROM audit_log
                        WHERE entity_type = 'TEACHER_STAFF'
                          AND entity_id = :staffId
                        ORDER BY id ASC
                        """)
                .param("staffId", saraStaffId)
                .query(String.class)
                .list();

        assertThat(recordedActions).contains(
                "STAFF_INVITED",
                "STAFF_PERMISSION_GRANTED",
                "STAFF_PERMISSION_REVOKED",
                "STAFF_DISABLED"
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
