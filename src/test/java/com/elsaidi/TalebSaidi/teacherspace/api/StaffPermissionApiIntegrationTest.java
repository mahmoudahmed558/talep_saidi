package com.elsaidi.TalebSaidi.teacherspace.api;

import com.elsaidi.TalebSaidi.common.security.PermissionBundle;
import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.common.security.StaffPermission;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.identity.api.LoginRequest;
import com.elsaidi.TalebSaidi.identity.api.UserAccountView;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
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

import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Exhaustive integration proof for TEN-003 (Staff Permission Catalog):
 * <ul>
 *   <li>Tests allow/deny individually for EVERY ONE of the 7 canonical permission keys.</li>
 *   <li>Proves immediate revocation and suspension effect on the exact same unexpired JWT.</li>
 *   <li>Verifies all 4 optional bundles (CONTENT, EXAM, GRADING, FULL) + individual overrides.</li>
 *   <li>Verifies disallowed publish/unknown keys fail closed.</li>
 * </ul>
 */
@SpringBootTest
@EnabledIf("isPostgres18Available")
class StaffPermissionApiIntegrationTest {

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
    @DisplayName("TEN-003: Exhaustive allow/deny for ALL 7 permission keys + immediate revocation without re-login")
    void allSevenPermissionKeys_individualAllowAndDenyAndImmediateRevoke() throws Exception {
        String pass = "PermPass#2026";
        String hash = passwordHashService.hash(pass);

        String adminToken = createAndLogin("01066551101", "perm-admin1@test.com", hash, pass, UserRole.SUPER_ADMIN);
        UserAccountView teacher = userLifecycleService.createAccount("01066551102", "perm-t1@test.com", hash, "أ. طارق", UserRole.TEACHER, true);
        String teacherToken = loginAndGetToken("01066551102", pass);
        UserAccountView moderator = userLifecycleService.createAccount("01066551103", "perm-m1@test.com", hash, "المساعد عمر", UserRole.MODERATOR, true);
        String moderatorToken = loginAndGetToken("01066551103", pass);

        // Create teacher space & bind moderator
        createTeacherSpace(adminToken, teacher.id(), "أ. طارق", "tarek-math", "رياضيات");
        addStaff(teacherToken, moderator.id());

        // 1. Catalog endpoint exposes exactly 7 permissions and 4 bundles
        mockMvc.perform(get("/api/v1/teacher/staff/permissions/catalog")
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.permissions", hasSize(7)))
                .andExpect(jsonPath("$.data.bundles", hasSize(4)));

        // 2. Owner teacher automatically has ALLOW for all 7 keys
        for (StaffPermission key : StaffPermission.values()) {
            mockMvc.perform(get("/api/v1/teacher/spaces/" + teacher.id() + "/access-check/" + key.name())
                            .header("Authorization", "Bearer " + teacherToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.allowed").value(true));
        }

        // 3. Initially moderator has 0 permissions -> DENY (403) for all 7 keys
        for (StaffPermission key : StaffPermission.values()) {
            mockMvc.perform(get("/api/v1/teacher/spaces/" + teacher.id() + "/access-check/" + key.name())
                            .header("Authorization", "Bearer " + moderatorToken))
                    .andExpect(status().isForbidden());
        }

        // 4. For EACH of the 7 keys individually: grant -> ALLOW 200 (other 6 DENY 403) -> revoke -> IMMEDIATE DENY 403
        for (StaffPermission targetKey : StaffPermission.values()) {
            // Grant single key (also verify idempotency by granting twice)
            String grantBody = objectMapper.writeValueAsString(new ModifyStaffPermissionsRequest(Set.of(targetKey)));
            mockMvc.perform(post("/api/v1/teacher/staff/" + moderator.id() + "/permissions/grant")
                            .header("Authorization", "Bearer " + teacherToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(grantBody))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.permissions", containsInAnyOrder(targetKey.name())));

            mockMvc.perform(post("/api/v1/teacher/staff/" + moderator.id() + "/permissions/grant")
                            .header("Authorization", "Bearer " + teacherToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(grantBody))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.permissions", hasSize(1)));

            // Verify ALLOW for targetKey and DENY for every other key using the SAME unexpired JWT
            for (StaffPermission checkKey : StaffPermission.values()) {
                var action = mockMvc.perform(get("/api/v1/teacher/spaces/" + teacher.id() + "/access-check/" + checkKey.name())
                        .header("Authorization", "Bearer " + moderatorToken));
                if (checkKey == targetKey) {
                    action.andExpect(status().isOk())
                            .andExpect(jsonPath("$.data.permission").value(targetKey.name()))
                            .andExpect(jsonPath("$.data.allowed").value(true));
                } else {
                    action.andExpect(status().isForbidden());
                }
            }

            // Revoke single key -> takes effect IMMEDIATELY on the exact same JWT!
            mockMvc.perform(post("/api/v1/teacher/staff/" + moderator.id() + "/permissions/revoke")
                            .header("Authorization", "Bearer " + teacherToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(grantBody))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.permissions", hasSize(0)));

            mockMvc.perform(get("/api/v1/teacher/spaces/" + teacher.id() + "/access-check/" + targetKey.name())
                            .header("Authorization", "Bearer " + moderatorToken))
                    .andExpect(status().isForbidden());
        }

        // 5. Disallowed / unknown keys (e.g. PUBLISH) fail closed cleanly with 400
        mockMvc.perform(post("/api/v1/teacher/staff/" + moderator.id() + "/permissions/grant")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"permissions\":[\"PUBLISH\"]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("GEN-002"));

        mockMvc.perform(get("/api/v1/teacher/spaces/" + teacher.id() + "/access-check/PUBLISH")
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("TEN-011"));
    }

    @Test
    @DisplayName("TEN-003: Ready-made bundles (CONTENT/EXAM/GRADING/FULL), individual customization, and immediate suspension cutoff")
    void bundlesAndImmediateSuspensionCutoff_success() throws Exception {
        String pass = "PermPass#2026";
        String hash = passwordHashService.hash(pass);

        String adminToken = createAndLogin("01066552201", "perm-admin2@test.com", hash, pass, UserRole.SUPER_ADMIN);
        UserAccountView teacher = userLifecycleService.createAccount("01066552202", "perm-t2@test.com", hash, "أ. خالد", UserRole.TEACHER, true);
        String teacherToken = loginAndGetToken("01066552202", pass);
        UserAccountView moderator = userLifecycleService.createAccount("01066552203", "perm-m2@test.com", hash, "المساعد كريم", UserRole.MODERATOR, true);
        String moderatorToken = loginAndGetToken("01066552203", pass);

        createTeacherSpace(adminToken, teacher.id(), "أ. خالد", "khaled-chem", "كيمياء");
        addStaff(teacherToken, moderator.id());

        // 1. Apply CONTENT bundle (CONTENT_WRITE + VIDEO_UPLOAD)
        mockMvc.perform(put("/api/v1/teacher/staff/" + moderator.id() + "/permissions/bundle/CONTENT")
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.permissions", containsInAnyOrder("CONTENT_WRITE", "VIDEO_UPLOAD")));

        assertPermissionMatrix(teacher.id(), moderatorToken, PermissionBundle.CONTENT.getPermissions());

        // 2. Apply EXAM bundle (replace mode -> replaces CONTENT with QUESTION_WRITE + EXAM_DRAFT)
        mockMvc.perform(put("/api/v1/teacher/staff/" + moderator.id() + "/permissions/bundle/EXAM")
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.permissions", containsInAnyOrder("QUESTION_WRITE", "EXAM_DRAFT")));

        assertPermissionMatrix(teacher.id(), moderatorToken, PermissionBundle.EXAM.getPermissions());

        // 3. Apply GRADING bundle with merge=true -> combines EXAM + GRADING (4 keys)
        mockMvc.perform(put("/api/v1/teacher/staff/" + moderator.id() + "/permissions/bundle/GRADING?merge=true")
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.permissions", containsInAnyOrder(
                        "QUESTION_WRITE", "EXAM_DRAFT", "ESSAY_GRADE", "STUDENTS_VIEW")));

        assertPermissionMatrix(teacher.id(), moderatorToken, EnumSet.of(
                StaffPermission.QUESTION_WRITE,
                StaffPermission.EXAM_DRAFT,
                StaffPermission.ESSAY_GRADE,
                StaffPermission.STUDENTS_VIEW));

        // 4. Apply FULL bundle -> all 7 keys allowed, then customize by revoking REPORTS_VIEW
        mockMvc.perform(put("/api/v1/teacher/staff/" + moderator.id() + "/permissions/bundle/FULL")
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.permissions", hasSize(7)));

        assertPermissionMatrix(teacher.id(), moderatorToken, EnumSet.allOf(StaffPermission.class));

        mockMvc.perform(post("/api/v1/teacher/staff/" + moderator.id() + "/permissions/revoke")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ModifyStaffPermissionsRequest(Set.of(StaffPermission.REPORTS_VIEW)))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.permissions", hasSize(6)));

        EnumSet<StaffPermission> sixKeys = EnumSet.allOf(StaffPermission.class);
        sixKeys.remove(StaffPermission.REPORTS_VIEW);
        assertPermissionMatrix(teacher.id(), moderatorToken, sixKeys);

        // 5. Disabling the assistant IMMEDIATELY revokes effective access across all keys (same JWT!)
        mockMvc.perform(patch("/api/v1/teacher/staff/" + moderator.id() + "/disable")
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isOk());

        assertPermissionMatrix(teacher.id(), moderatorToken, Set.of());

        // Re-enabling immediately restores the 6 granted keys
        mockMvc.perform(patch("/api/v1/teacher/staff/" + moderator.id() + "/enable")
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isOk());

        assertPermissionMatrix(teacher.id(), moderatorToken, sixKeys);

        // 6. Suspending teacher space IMMEDIATELY denies both moderator (403) and teacher (401 revoked session)
        mockMvc.perform(patch("/api/v1/admin/teachers/" + teacher.id() + "/suspend")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        assertPermissionMatrix(teacher.id(), moderatorToken, Set.of());
        mockMvc.perform(get("/api/v1/teacher/spaces/" + teacher.id() + "/access-check/" + StaffPermission.CONTENT_WRITE.name())
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isUnauthorized());

        // Reactivate teacher space -> teacher re-authenticates with fresh session & revokes all moderator keys
        mockMvc.perform(patch("/api/v1/admin/teachers/" + teacher.id() + "/activate")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());
        teacherToken = loginAndGetToken("01066552202", pass);

        mockMvc.perform(put("/api/v1/teacher/staff/" + moderator.id() + "/permissions")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ReplaceStaffPermissionsRequest(Set.of()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.permissions", hasSize(0)));

        assertPermissionMatrix(teacher.id(), moderatorToken, Set.of());
    }

    private void assertPermissionMatrix(UUID teacherId, String token, Set<StaffPermission> expectedAllowed) throws Exception {
        for (StaffPermission perm : StaffPermission.values()) {
            var req = mockMvc.perform(get("/api/v1/teacher/spaces/" + teacherId + "/access-check/" + perm.name())
                    .header("Authorization", "Bearer " + token));
            if (expectedAllowed.contains(perm)) {
                req.andExpect(status().isOk());
            } else {
                req.andExpect(status().isForbidden());
            }
        }
    }

    private void createTeacherSpace(String adminToken, UUID teacherId, String displayName, String slug, String subject) throws Exception {
        mockMvc.perform(post("/api/v1/admin/teachers")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                teacherId, displayName, slug, subject, "نبذة", 5000, 5))))
                .andExpect(status().isCreated());
    }

    private void addStaff(String teacherToken, UUID staffUserId) throws Exception {
        mockMvc.perform(post("/api/v1/teacher/staff")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AddStaffRequest(staffUserId))))
                .andExpect(status().isCreated());
    }

    private String createAndLogin(String phone, String email, String hash, String rawPass, UserRole role) throws Exception {
        userLifecycleService.createAccount(phone, email, hash, "User " + role.name(), role, true);
        return loginAndGetToken(phone, rawPass);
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
