package com.elsaidi.TalebSaidi.media.api;

import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.common.security.StaffPermission;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.identity.api.LoginRequest;
import com.elsaidi.TalebSaidi.identity.api.UserAccountView;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.GradeLevel;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.teacherspace.api.AddStaffRequest;
import com.elsaidi.TalebSaidi.teacherspace.api.CreateTeacherSpaceRequest;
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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end integration tests for MED-003 (Direct Video Upload API):
 * <ul>
 *   <li>Server issues direct upload ticket without receiving or proxying video payload (DoD).</li>
 *   <li>Pending {@code video_assets} row persisted in database with status {@code UPLOADING}.</li>
 *   <li>Quota enforcement (maxVideoAssets ceiling triggers 409 Conflict).</li>
 *   <li>Teacher and Moderator with {@code VIDEO_UPLOAD} permission authorized.</li>
 *   <li>Moderator without {@code VIDEO_UPLOAD}, Student, and Anonymous rejected.</li>
 *   <li>Strict tenant isolation: Teacher B cannot read or access Teacher A's video assets.</li>
 * </ul>
 */
@SpringBootTest
@EnabledIf("isPostgres18Available")
class VideoUploadApiIntegrationTest {

    private static Postgres18TestServer postgres;

    @Autowired private WebApplicationContext webApplicationContext;
    @Autowired private UserLifecycleService userLifecycleService;
    @Autowired private PasswordHashService passwordHashService;
    private final ObjectMapper objectMapper = new ObjectMapper();
    @Autowired private JdbcClient jdbcClient;
    @Autowired private RateLimitStore rateLimitStore;

    private MockMvc mockMvc;

    private static boolean fixtureReady = false;
    private static UUID teacherAId;
    private static String teacherAToken;
    private static UUID moderatorAId;
    private static String moderatorAToken;
    private static UUID teacherBId;
    private static String teacherBToken;
    private static String studentToken;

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
            String pass = "Upload#Secure2026";
            String hash = passwordHashService.hash(pass);

            // Admin
            try {
                userLifecycleService.createAccount("01077661101", "vid-admin@test.com", hash, "Admin", UserRole.SUPER_ADMIN, true);
            } catch (Exception ignored) {}
            String adminToken = loginAndGetToken("01077661101", pass);

            // Teacher A
            try {
                UserAccountView tA = userLifecycleService.createAccount("01077661102", "vid-ta@test.com", hash, "Teacher A", UserRole.TEACHER, true);
                teacherAId = tA.id();
            } catch (Exception ignored) {
                teacherAId = jdbcClient.sql("SELECT id FROM users WHERE phone = '01077661102'").query(UUID.class).single();
            }
            teacherAToken = loginAndGetToken("01077661102", pass);

            // Moderator A
            try {
                UserAccountView mA = userLifecycleService.createAccount("01077661103", "vid-ma@test.com", hash, "Moderator A", UserRole.MODERATOR, true);
                moderatorAId = mA.id();
            } catch (Exception ignored) {
                moderatorAId = jdbcClient.sql("SELECT id FROM users WHERE phone = '01077661103'").query(UUID.class).single();
            }
            moderatorAToken = loginAndGetToken("01077661103", pass);

            // Teacher B
            try {
                UserAccountView tB = userLifecycleService.createAccount("01077661104", "vid-tb@test.com", hash, "Teacher B", UserRole.TEACHER, true);
                teacherBId = tB.id();
            } catch (Exception ignored) {
                teacherBId = jdbcClient.sql("SELECT id FROM users WHERE phone = '01077661104'").query(UUID.class).single();
            }
            teacherBToken = loginAndGetToken("01077661104", pass);

            // Student
            try {
                userLifecycleService.createStudentAccount("01077661105", null, hash, "Student", GradeLevel.SEC_3, "أسيوط", null, true);
            } catch (Exception ignored) {}
            studentToken = loginAndGetToken("01077661105", pass);

            // Provision Teacher Spaces
            try {
                mockMvc.perform(post("/api/v1/admin/teachers")
                                .header("Authorization", "Bearer " + adminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(teacherAId, "أستاذ الفيزياء", "physics-a", "فيزياء", "بيو", 1000, 10))))
                        .andExpect(status().isCreated());
            } catch (AssertionError ignored) {}

            try {
                mockMvc.perform(post("/api/v1/admin/teachers")
                                .header("Authorization", "Bearer " + adminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(teacherBId, "أستاذ الكيمياء", "chem-b", "كيمياء", "بيو", 1000, 10))))
                        .andExpect(status().isCreated());
            } catch (AssertionError ignored) {}

            // Add Moderator A to Teacher A space with VIDEO_UPLOAD permission
            try {
                mockMvc.perform(post("/api/v1/teacher/staff")
                                .header("Authorization", "Bearer " + teacherAToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new AddStaffRequest(moderatorAId))))
                        .andExpect(status().isCreated());
            } catch (AssertionError ignored) {}

            mockMvc.perform(post("/api/v1/teacher/staff/" + moderatorAId + "/permissions/grant")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"permissions\":[\"VIDEO_UPLOAD\"]}"));

            fixtureReady = true;
        }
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

    @Test
    @DisplayName("MED-003: Teacher can request direct upload ticket; video_assets pending row is created; Spring never receives file payload")
    void teacherCanRequestDirectUploadTicketAndPersistAssetPending() throws Exception {
        String requestJson = """
                {
                    "title": "محاضرة قوانين نيوتن - الجزء الأول",
                    "expectedSizeBytes": 104857600
                }
                """;

        MvcResult result = mockMvc.perform(post("/api/v1/teacher/videos/uploads")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestJson))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.assetId").isString())
                .andExpect(jsonPath("$.data.provider").value("mock"))
                .andExpect(jsonPath("$.data.providerVideoId").isString())
                .andExpect(jsonPath("$.data.uploadUrl").isString())
                .andExpect(jsonPath("$.data.protocol").value("TUS"))
                .andExpect(jsonPath("$.data.expiresAt").isNotEmpty())
                .andExpect(jsonPath("$.data.uploadHeaders['X-Mock-Upload-Token']").isString())
                .andExpect(jsonPath("$.data.uploadHeaders", not(hasKey("apiKey"))))
                .andExpect(jsonPath("$.data.uploadHeaders", not(hasKey("AccessKey"))))
                .andReturn();

        UUID assetId = UUID.fromString(objectMapper.readTree(result.getResponse().getContentAsString()).at("/data/assetId").asText());
        String providerVideoId = objectMapper.readTree(result.getResponse().getContentAsString()).at("/data/providerVideoId").asText();

        // Verify in database: row in video_assets table is UPLOADING
        var dbRow = jdbcClient.sql("SELECT status, title, teacher_id, duration_sec FROM video_assets WHERE id = :id")
                .param("id", assetId)
                .query()
                .singleRow();

        assertThat(dbRow.get("status")).isEqualTo("UPLOADING");
        assertThat(dbRow.get("title")).isEqualTo("محاضرة قوانين نيوتن - الجزء الأول");
        assertThat(dbRow.get("teacher_id")).isEqualTo(teacherAId);
        assertThat(dbRow.get("duration_sec")).isNull();

        // Verify teacher can fetch this video asset via GET /api/v1/teacher/videos/{assetId}
        mockMvc.perform(get("/api/v1/teacher/videos/" + assetId)
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(assetId.toString()))
                .andExpect(jsonPath("$.data.providerVideoId").value(providerVideoId))
                .andExpect(jsonPath("$.data.status").value("UPLOADING"));
    }

    @Test
    @DisplayName("MED-003 DoD: Spring application server strictly rejects raw multipart video payload (HTTP 415)")
    void serverRejectsRawMultipartVideoPayload() throws Exception {
        MockMultipartFile fakeVideoFile = new MockMultipartFile(
                "video",
                "lecture.mp4",
                "video/mp4",
                new byte[]{0x00, 0x00, 0x00, 0x18, 0x66, 0x74, 0x79, 0x70}
        );

        // Submitting multipart form-data to the upload ticket endpoint must fail
        mockMvc.perform(multipart("/api/v1/teacher/videos/uploads")
                        .file(fakeVideoFile)
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isUnsupportedMediaType());
    }

    @Test
    @DisplayName("MED-003: Moderator with VIDEO_UPLOAD permission can request upload ticket for teacher space")
    void moderatorWithVideoUploadPermissionCanRequestUpload() throws Exception {
        String requestJson = """
                {
                    "title": "حل تمارين الكهرومغناطيسية بواسطة المساعد"
                }
                """;

        MvcResult result = mockMvc.perform(post("/api/v1/teacher/videos/uploads")
                        .header("Authorization", "Bearer " + moderatorAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestJson))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.assetId").isString())
                .andReturn();

        UUID assetId = UUID.fromString(objectMapper.readTree(result.getResponse().getContentAsString()).at("/data/assetId").asText());

        // Verify in DB: teacher_id is Teacher A, but uploaded_by is Moderator A!
        var dbRow = jdbcClient.sql("SELECT teacher_id, uploaded_by, status FROM video_assets WHERE id = :id")
                .param("id", assetId)
                .query()
                .singleRow();

        assertThat(dbRow.get("teacher_id")).isEqualTo(teacherAId);
        assertThat(dbRow.get("uploaded_by")).isEqualTo(moderatorAId);
        assertThat(dbRow.get("status")).isEqualTo("UPLOADING");
    }

    @Test
    @DisplayName("MED-003: Moderator WITHOUT VIDEO_UPLOAD permission is rejected with 403 Forbidden")
    void moderatorWithoutVideoUploadPermissionIsForbidden() throws Exception {
        // Revoke VIDEO_UPLOAD permission from Moderator A
        mockMvc.perform(post("/api/v1/teacher/staff/" + moderatorAId + "/permissions/revoke")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"permissions\":[\"VIDEO_UPLOAD\"]}"))
                .andExpect(status().isOk());

        try {
            mockMvc.perform(post("/api/v1/teacher/videos/uploads")
                            .header("Authorization", "Bearer " + moderatorAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"title\":\"محاولة رفع دون إذن\"}"))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("SEC-002"));
        } finally {
            // Restore VIDEO_UPLOAD permission for other tests
            mockMvc.perform(post("/api/v1/teacher/staff/" + moderatorAId + "/permissions/grant")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"permissions\":[\"VIDEO_UPLOAD\"]}"))
                    .andExpect(status().isOk());
        }
    }

    @Test
    @DisplayName("MED-003: Students and Anonymous users cannot access video upload API (403/401)")
    void studentAndAnonymousCannotRequestUpload() throws Exception {
        mockMvc.perform(post("/api/v1/teacher/videos/uploads")
                        .header("Authorization", "Bearer " + studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Student upload attempt\"}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/teacher/videos/uploads")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Anonymous upload attempt\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("MED-003: Server-side video quota ceiling blocks upload ticket with 409 Conflict (VIDEO_QUOTA_EXCEEDED)")
    void videoQuotaExceededRejection() throws Exception {
        // Artificially lower Teacher B's max_video_assets to 0 in DB
        jdbcClient.sql("UPDATE teacher_profiles SET max_video_assets = 0 WHERE user_id = :id")
                .param("id", teacherBId)
                .update();

        try {
            mockMvc.perform(post("/api/v1/teacher/videos/uploads")
                            .header("Authorization", "Bearer " + teacherBToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"title\":\"محاولة رفع تتجاوز الحصة\"}"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("TEN-013"));
        } finally {
            // Reset quota
            jdbcClient.sql("UPDATE teacher_profiles SET max_video_assets = 500 WHERE user_id = :id")
                    .param("id", teacherBId)
                    .update();
        }
    }

    @Test
    @DisplayName("MED-003: Cross-tenant isolation: Teacher B cannot view Teacher A's video asset (404 NOT_FOUND)")
    void crossTenantIsolationEnforced() throws Exception {
        // Teacher A creates video ticket
        MvcResult res = mockMvc.perform(post("/api/v1/teacher/videos/uploads")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"فيديو الأستاذ أ الخاص\"}"))
                .andExpect(status().isCreated())
                .andReturn();

        UUID assetAId = UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/assetId").asText());

        // Teacher B attempts to view Teacher A's video asset
        mockMvc.perform(get("/api/v1/teacher/videos/" + assetAId)
                        .header("Authorization", "Bearer " + teacherBToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("MED-001"));

        // Teacher B listing videos does not contain Teacher A's asset
        MvcResult listRes = mockMvc.perform(get("/api/v1/teacher/videos")
                        .header("Authorization", "Bearer " + teacherBToken))
                .andExpect(status().isOk())
                .andReturn();

        assertThat(listRes.getResponse().getContentAsString()).doesNotContain(assetAId.toString());
    }
}
