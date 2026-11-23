package com.elsaidi.TalebSaidi.teacherspace.api;

import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.identity.api.LoginRequest;
import com.elsaidi.TalebSaidi.identity.api.SupportActionReasonRequest;
import com.elsaidi.TalebSaidi.identity.api.SupportResendOtpRequest;
import com.elsaidi.TalebSaidi.identity.api.UserAccountView;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.GradeLevel;
import com.elsaidi.TalebSaidi.identity.domain.OtpPurpose;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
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
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Security & functional integration proof for TEN-007 (SUPPORT Scope):
 * <ul>
 *   <li>Deny matrix proving {@code SUPPORT} gets {@code 403 FORBIDDEN} across ALL super-admin,
 *       teacher, student, and actuator endpoints.</li>
 *   <li>Strict student-only target scope (non-students hidden in search and rejected with {@code 403 SUP-001}).</li>
 *   <li>Mandatory operational reason enforcement and immutable {@code audit_log} trail.</li>
 *   <li>Verified device/session revocation & policy-compliant OTP resend without leaking passwords/tokens/OTPs.</li>
 * </ul>
 */
@SpringBootTest
@EnabledIf("isPostgres18Available")
class SupportScopeIntegrationTest {

    private static Postgres18TestServer postgres;

    @Autowired private WebApplicationContext webApplicationContext;
    @Autowired private UserLifecycleService userLifecycleService;
    @Autowired private PasswordHashService passwordHashService;
    @Autowired private RateLimitStore rateLimitStore;
    @Autowired private JdbcClient jdbcClient;

    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper();

    private static boolean fixtureReady = false;
    private static UUID adminId;
    private static UUID teacherId;
    private static UUID activeStudentId;
    private static UUID pendingStudentId;
    private static UUID suspendedStudentId;
    private static UUID supportActorId;
    private static String supportToken;
    private static String activeStudentToken;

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
            String pass = "SupportPass#2026";
            String hash = passwordHashService.hash(pass);

            adminId = userLifecycleService.createAccount("01022111101", "sup-adm@test.com", hash, "TargetSuperAdmin", UserRole.SUPER_ADMIN, true).id();
            String adminToken = loginAndGetToken("01022111101", pass);

            teacherId = userLifecycleService.createAccount("01022111102", "sup-t@test.com", hash, "TargetTeacherMatchName", UserRole.TEACHER, true).id();
            mockMvc.perform(post("/api/v1/admin/teachers")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                    teacherId, "Teacher", "sup-teacher", "رياضيات", null, 5000, 5))))
                    .andExpect(status().isCreated());

            UserAccountView supportUser = userLifecycleService.createAccount("01022111103", "sup-agent@test.com", hash, "موظف الدعم الفني", UserRole.SUPPORT, true);
            supportActorId = supportUser.id();
            supportToken = loginAndGetToken("01022111103", pass);

            activeStudentId = userLifecycleService.createStudentAccount("01022111104", null, hash, "TargetMatchName الطالب النشط", GradeLevel.SEC_3, "المنيا", "01099998888", true).id();
            activeStudentToken = loginStudentWithDevice("01022111104", pass, "dev-fingerprint-001");

            pendingStudentId = userLifecycleService.createStudentAccount("01022111105", null, hash, "طالب معلق", GradeLevel.SEC_2, "سوهاج", null, false).id();

            suspendedStudentId = userLifecycleService.createStudentAccount("01022111106", null, hash, "طالب موقوف", GradeLevel.SEC_1, "قنا", null, true).id();
            userLifecycleService.suspendAccount(suspendedStudentId);

            fixtureReady = true;
        }
    }

    static Stream<Arguments> forbiddenEndpointsForSupport() {
        return Stream.of(
                // SUPER_ADMIN routes
                Arguments.of("GET", "/api/v1/admin/teachers", null),
                Arguments.of("POST", "/api/v1/admin/teachers", "{}"),
                Arguments.of("POST", "/api/v1/admin/teachers/onboard", "{}"),
                Arguments.of("GET", "/api/v1/admin/teachers/{teacherId}", null),
                Arguments.of("PATCH", "/api/v1/admin/teachers/{teacherId}/activate", null),
                Arguments.of("PATCH", "/api/v1/admin/teachers/{teacherId}/suspend", null),
                Arguments.of("PATCH", "/api/v1/admin/teachers/{teacherId}/limits", "{\"maxStudents\":100,\"maxStaff\":5}"),
                Arguments.of("DELETE", "/api/v1/admin/teachers/{teacherId}", null),
                Arguments.of("GET", "/api/v1/admin/teachers/{teacherId}/quotas", null),
                Arguments.of("POST", "/api/v1/admin/users/{studentId}/suspend", null),
                Arguments.of("POST", "/api/v1/admin/users/{studentId}/reactivate", null),
                Arguments.of("GET", "/actuator/metrics", null),
                // TEACHER & MODERATOR workspace routes
                Arguments.of("GET", "/api/v1/teacher/me", null),
                Arguments.of("GET", "/api/v1/teacher/owner-profile", null),
                Arguments.of("GET", "/api/v1/teacher/profile", null),
                Arguments.of("PUT", "/api/v1/teacher/profile", "{\"displayName\":\"X\",\"subject\":\"Y\"}"),
                Arguments.of("GET", "/api/v1/teacher/quotas", null),
                Arguments.of("GET", "/api/v1/teacher/staff", null),
                Arguments.of("GET", "/api/v1/teacher/team", null),
                Arguments.of("POST", "/api/v1/teacher/staff", "{\"staffUserId\":\"00000000-0000-0000-0000-000000000000\"}"),
                Arguments.of("POST", "/api/v1/teacher/staff/invite", "{}"),
                Arguments.of("GET", "/api/v1/teacher/scope", null),
                Arguments.of("GET", "/api/v1/teacher/spaces/{teacherId}/profile", null),
                Arguments.of("GET", "/api/v1/teacher/staff/permissions/catalog", null),
                // STUDENT portal routes
                Arguments.of("GET", "/api/v1/student/profile/me", null)
        );
    }

    @ParameterizedTest(name = "SUPPORT DENY: {0} {1}")
    @MethodSource("forbiddenEndpointsForSupport")
    @DisplayName("TEN-007: SUPPORT receives strict 403 FORBIDDEN on ALL super-admin, teacher, and student endpoints")
    void supportRole_deniedOnAllForbiddenEndpoints(String method, String pathTemplate, String jsonBody) throws Exception {
        String path = pathTemplate
                .replace("{teacherId}", teacherId.toString())
                .replace("{studentId}", activeStudentId.toString());

        var req = request(HttpMethod.valueOf(method), path)
                .header("Authorization", "Bearer " + supportToken);
        if (jsonBody != null) {
            req.contentType(MediaType.APPLICATION_JSON).content(jsonBody);
        }

        mockMvc.perform(req)
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("TEN-007: Bounded student-only search, target guard (SUP-001), redacted views, mandatory reason, audited reset & OTP resend")
    void supportTriageWorkflow_boundedAndAuditedWithoutSecretLeaks() throws Exception {
        // 1. Inspect bounded SUPPORT permission catalog
        mockMvc.perform(get("/api/v1/support/scope")
                        .header("Authorization", "Bearer " + supportToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.grantedPermissions", hasSize(3)))
                .andExpect(jsonPath("$.data.forbiddenAreas").isArray());

        // 2. Missing/short reason fails closed (400 SUP-002)
        mockMvc.perform(get("/api/v1/support/students/search")
                        .queryParam("query", "الطالب")
                        .queryParam("reason", "no")
                        .header("Authorization", "Bearer " + supportToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SUP-002"));

        // 3. Search matching BOTH a teacher ("TargetTeacherMatchName") and a student ("TargetMatchName...") returns ONLY student!
        MvcResult searchRes = mockMvc.perform(get("/api/v1/support/students/search")
                        .queryParam("query", "MatchName")
                        .queryParam("reason", "تذكرة دعم فني #1042 - استفسار طالب")
                        .header("Authorization", "Bearer " + supportToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].userId").value(activeStudentId.toString()))
                .andExpect(jsonPath("$.data[0].activeSessionPresent").value(true))
                .andReturn();

        String searchJson = searchRes.getResponse().getContentAsString();
        assertNoSecretOrRawPiiLeaked(searchJson, "01022111104");

        // 4. Targeting TEACHER or SUPER_ADMIN by direct ID is strictly DENIED (403 SUP-001) and audited
        mockMvc.perform(get("/api/v1/support/students/" + teacherId)
                        .queryParam("reason", "محاولة غير مصرح بها للوصول لبيانات أستاذ")
                        .header("Authorization", "Bearer " + supportToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SUP-001"));

        mockMvc.perform(post("/api/v1/support/students/" + adminId + "/devices/reset")
                        .header("Authorization", "Bearer " + supportToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SupportActionReasonRequest("محاولة إعادة ضبط جهاز سوبر أدمن"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SUP-001"));

        // 5. Support resets active student's device & session -> student's active JWT becomes IMMEDIATELY invalid (401)!
        mockMvc.perform(get("/api/v1/student/profile/me")
                        .header("Authorization", "Bearer " + activeStudentToken))
                .andExpect(status().isOk());

        MvcResult resetRes = mockMvc.perform(post("/api/v1/support/students/" + activeStudentId + "/devices/reset")
                        .header("Authorization", "Bearer " + supportToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SupportActionReasonRequest("الطالب غيّر هاتفه بعد فقدان الجهاز القديم #201"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.revokedDevicesCount").value(1))
                .andReturn();
        assertNoSecretOrRawPiiLeaked(resetRes.getResponse().getContentAsString(), "01022111104");

        mockMvc.perform(get("/api/v1/student/profile/me")
                        .header("Authorization", "Bearer " + activeStudentToken))
                .andExpect(status().isUnauthorized());

        // 6. OTP Resend obeys policy:
        //    - PENDING student allows REGISTER
        //    - ACTIVE student rejects REGISTER (400 IDN-004), allows RESET_PASSWORD
        //    - SUSPENDED student rejects any OTP (400 IDN-004)
        MvcResult otpRes = mockMvc.perform(post("/api/v1/support/students/" + pendingStudentId + "/otp/resend")
                        .header("Authorization", "Bearer " + supportToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SupportResendOtpRequest(
                                OtpPurpose.REGISTER, "لم يصل رمز تفعيل التسجيل الأول على الشبكة"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.purpose").value("REGISTER"))
                .andExpect(jsonPath("$.data.challengeId").isNotEmpty())
                .andReturn();
        String otpBody = otpRes.getResponse().getContentAsString();
        assertNoSecretOrRawPiiLeaked(otpBody, "01022111105");
        assertThat(otpBody).doesNotContain("otpCode").doesNotContain("plainCode");

        mockMvc.perform(post("/api/v1/support/students/" + activeStudentId + "/otp/resend")
                        .header("Authorization", "Bearer " + supportToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SupportResendOtpRequest(
                                OtpPurpose.REGISTER, "اختبار سياسة إرسال REGISTER لحساب نشط"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("IDN-004"));

        mockMvc.perform(post("/api/v1/support/students/" + suspendedStudentId + "/otp/resend")
                        .header("Authorization", "Bearer " + supportToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SupportResendOtpRequest(
                                OtpPurpose.RESET_PASSWORD, "اختبار سياسة إرسال OTP لحساب موقوف"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("IDN-004"));

        // 7. Audit log captured ALL support triage operations and reasons
        List<String> supportAuditActions = jdbcClient.sql("""
                        SELECT action
                        FROM audit_log
                        WHERE actor_id = :actorId
                        ORDER BY id ASC
                        """)
                .param("actorId", supportActorId)
                .query(String.class)
                .list();

        assertThat(supportAuditActions).contains(
                "SUPPORT_STUDENT_SEARCH",
                "SUPPORT_DENIED_NON_STUDENT_ACCESS",
                "SUPPORT_DEVICE_SESSION_RESET",
                "SUPPORT_OTP_RESEND"
        );
    }

    private void assertNoSecretOrRawPiiLeaked(String body, String rawPhone) {
        assertThat(body)
                .doesNotContain("passwordHash")
                .doesNotContain("activeSessionId")
                .doesNotContain("refreshToken")
                .doesNotContain("$2a$")
                .doesNotContain(rawPhone);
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

    private String loginStudentWithDevice(String phone, String password, String deviceFingerprint) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Device-Fingerprint", deviceFingerprint)
                        .header("X-Device-Label", "Android Support Test")
                        .content(objectMapper.writeValueAsString(new LoginRequest(phone, password))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString())
                .at("/data/accessToken/accessToken").asText();
    }
}
