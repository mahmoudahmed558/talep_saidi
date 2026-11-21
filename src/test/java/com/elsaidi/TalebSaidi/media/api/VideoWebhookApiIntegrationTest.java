package com.elsaidi.TalebSaidi.media.api;

import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.identity.api.LoginRequest;
import com.elsaidi.TalebSaidi.identity.api.UserAccountView;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.media.infrastructure.video.MockVideoProvider;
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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Integration tests for MED-004 (Video Processing Webhook):
 * <ul>
 *   <li>HMAC-SHA256 signature verification over raw request body bytes.</li>
 *   <li>Idempotency: duplicated callbacks never corrupt state or duplicate side effects.</li>
 *   <li>Replay & out-of-order protection: delayed 'PROCESSING' never demotes 'READY'.</li>
 *   <li>Failure tracking with error reason.</li>
 *   <li>Safe graceful acknowledgment (200 OK) for unknown assets.</li>
 * </ul>
 */
@SpringBootTest
@EnabledIf("isPostgres18Available")
class VideoWebhookApiIntegrationTest {

    private static Postgres18TestServer postgres;

    @Autowired private WebApplicationContext webApplicationContext;
    @Autowired private UserLifecycleService userLifecycleService;
    @Autowired private PasswordHashService passwordHashService;
    private final ObjectMapper objectMapper = new ObjectMapper();
    @Autowired private JdbcClient jdbcClient;
    @Autowired private RateLimitStore rateLimitStore;

    private MockMvc mockMvc;

    private static boolean fixtureReady = false;
    private static UUID teacherId;
    private static String teacherToken;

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
            String pass = "Webhook#Secure2026";
            String hash = passwordHashService.hash(pass);

            try {
                userLifecycleService.createAccount("01088771101", "wh-admin@test.com", hash, "Admin", UserRole.SUPER_ADMIN, true);
            } catch (Exception ignored) {}
            String adminToken = loginAndGetToken("01088771101", pass);

            try {
                UserAccountView t = userLifecycleService.createAccount("01088771102", "wh-teacher@test.com", hash, "Teacher", UserRole.TEACHER, true);
                teacherId = t.id();
            } catch (Exception ignored) {
                teacherId = jdbcClient.sql("SELECT id FROM users WHERE phone = '01088771102'").query(UUID.class).single();
            }
            teacherToken = loginAndGetToken("01088771102", pass);

            try {
                mockMvc.perform(post("/api/v1/admin/teachers")
                                .header("Authorization", "Bearer " + adminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(teacherId, "أستاذ الرياضيات", "math-teacher", "رياضيات", "بيو", 1000, 10))))
                        .andExpect(status().isCreated());
            } catch (AssertionError ignored) {}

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

    private String createVideoTicketAndGetProviderVideoId(String title) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/teacher/videos/uploads")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"" + title + "\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/providerVideoId").asText();
    }

    @Test
    @DisplayName("MED-004: Valid webhook marks video READY and persists durationSec idempotently")
    void validWebhookMarksVideoReadyAndSetsDuration() throws Exception {
        String providerVideoId = createVideoTicketAndGetProviderVideoId("فيديو التفاضل والتكامل");

        String payload = """
                {
                    "providerVideoId": "%s",
                    "status": "READY",
                    "durationSec": 240
                }
                """.formatted(providerVideoId);
        byte[] payloadBytes = payload.getBytes(StandardCharsets.UTF_8);
        String signature = MockVideoProvider.signMockWebhook(payloadBytes);

        mockMvc.perform(post("/api/v1/webhooks/video")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-BunnyStream-Signature", signature)
                        .content(payloadBytes))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data").value("PROCESSED_READY"));

        // Verify DB state
        var row = jdbcClient.sql("SELECT status, duration_sec FROM video_assets WHERE provider_video_id = :pvid")
                .param("pvid", providerVideoId)
                .query()
                .singleRow();

        assertThat(row.get("status")).isEqualTo("READY");
        assertThat(((Number) row.get("duration_sec")).intValue()).isEqualTo(240);
    }

    @Test
    @DisplayName("MED-004: Valid Bunny Stream schema (VideoGuid, Status=4) marks video READY")
    void validBunnySchemaWebhookMarksVideoReady() throws Exception {
        String providerVideoId = createVideoTicketAndGetProviderVideoId("فيديو الهندسة الفراغية");

        String payload = """
                {
                    "VideoGuid": "%s",
                    "VideoLibraryId": 816383,
                    "Status": 4,
                    "StatusDescription": "Finished",
                    "Error": null
                }
                """.formatted(providerVideoId);
        byte[] payloadBytes = payload.getBytes(StandardCharsets.UTF_8);
        String signature = MockVideoProvider.signMockWebhook(payloadBytes);

        mockMvc.perform(post("/api/v1/webhooks/video")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-BunnyStream-Signature", signature)
                        .content(payloadBytes))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value("PROCESSED_READY"));

        var row = jdbcClient.sql("SELECT status FROM video_assets WHERE provider_video_id = :pvid")
                .param("pvid", providerVideoId)
                .query()
                .singleRow();

        assertThat(row.get("status")).isEqualTo("READY");
    }

    @Test
    @DisplayName("MED-004: Invalid signature returns 401 Unauthorized (VIDEO_WEBHOOK_SIGNATURE_INVALID); DB row remains UPLOADING")
    void invalidSignatureReturns401AndDoesNotMutateDb() throws Exception {
        String providerVideoId = createVideoTicketAndGetProviderVideoId("فيديو محمي بتوقيع سري");

        String payload = """
                {
                    "providerVideoId": "%s",
                    "status": "READY",
                    "durationSec": 150
                }
                """.formatted(providerVideoId);
        byte[] payloadBytes = payload.getBytes(StandardCharsets.UTF_8);

        mockMvc.perform(post("/api/v1/webhooks/video")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-BunnyStream-Signature", "deadbeef00000000111122223333444455556666777788889999aaaabbbbcccc")
                        .content(payloadBytes))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("MED-006"));

        // Verify DB row was NOT updated
        var row = jdbcClient.sql("SELECT status FROM video_assets WHERE provider_video_id = :pvid")
                .param("pvid", providerVideoId)
                .query()
                .singleRow();

        assertThat(row.get("status")).isEqualTo("UPLOADING");
    }

    @Test
    @DisplayName("MED-004: Missing signature header returns 401 Unauthorized")
    void missingSignatureReturns401() throws Exception {
        String payload = "{\"providerVideoId\":\"some-id\",\"status\":\"READY\"}";

        mockMvc.perform(post("/api/v1/webhooks/video")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("MED-006"));
    }

    @Test
    @DisplayName("MED-004: Duplicate webhook callback is idempotent (returns IGNORED_DUPLICATE, no DB corruption)")
    void duplicateWebhookIsIdempotent() throws Exception {
        String providerVideoId = createVideoTicketAndGetProviderVideoId("فيديو للاختبار التكراري");

        String payload = """
                {
                    "providerVideoId": "%s",
                    "status": "READY",
                    "durationSec": 300
                }
                """.formatted(providerVideoId);
        byte[] payloadBytes = payload.getBytes(StandardCharsets.UTF_8);
        String signature = MockVideoProvider.signMockWebhook(payloadBytes);

        // First delivery: PROCESSED_READY
        mockMvc.perform(post("/api/v1/webhooks/video")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-BunnyStream-Signature", signature)
                        .content(payloadBytes))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value("PROCESSED_READY"));

        // Duplicate delivery: IGNORED_DUPLICATE
        mockMvc.perform(post("/api/v1/webhooks/video")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-BunnyStream-Signature", signature)
                        .content(payloadBytes))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value("IGNORED_DUPLICATE"));

        var row = jdbcClient.sql("SELECT status, duration_sec FROM video_assets WHERE provider_video_id = :pvid")
                .param("pvid", providerVideoId)
                .query()
                .singleRow();

        assertThat(row.get("status")).isEqualTo("READY");
        assertThat(((Number) row.get("duration_sec")).intValue()).isEqualTo(300);
    }

    @Test
    @DisplayName("MED-004: Out-of-order delayed PROCESSING webhook does NOT demote an already READY video")
    void outOfOrderProcessingWebhookDoesNotDemoteReadyVideo() throws Exception {
        String providerVideoId = createVideoTicketAndGetProviderVideoId("فيديو ضد الترتيب العكسي");

        // 1. Video completes transcode first (READY)
        String readyPayload = """
                {
                    "providerVideoId": "%s",
                    "status": "READY",
                    "durationSec": 180
                }
                """.formatted(providerVideoId);
        byte[] readyBytes = readyPayload.getBytes(StandardCharsets.UTF_8);
        mockMvc.perform(post("/api/v1/webhooks/video")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-BunnyStream-Signature", MockVideoProvider.signMockWebhook(readyBytes))
                        .content(readyBytes))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value("PROCESSED_READY"));

        // 2. Delayed out-of-order transcode progress (Status: 3) webhook arrives later
        String processingPayload = """
                {
                    "VideoGuid": "%s",
                    "Status": 3,
                    "StatusDescription": "Transcoding"
                }
                """.formatted(providerVideoId);
        byte[] procBytes = processingPayload.getBytes(StandardCharsets.UTF_8);
        mockMvc.perform(post("/api/v1/webhooks/video")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-BunnyStream-Signature", MockVideoProvider.signMockWebhook(procBytes))
                        .content(procBytes))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value("IGNORED_OUT_OF_ORDER"));

        // Verify video is STILL in READY status
        var row = jdbcClient.sql("SELECT status FROM video_assets WHERE provider_video_id = :pvid")
                .param("pvid", providerVideoId)
                .query()
                .singleRow();

        assertThat(row.get("status")).isEqualTo("READY");
    }

    @Test
    @DisplayName("MED-004: Failed webhook transitions asset to FAILED and records failure_reason")
    void failedWebhookMarksVideoFailed() throws Exception {
        String providerVideoId = createVideoTicketAndGetProviderVideoId("فيديو تالف الترميز");

        String payload = """
                {
                    "VideoGuid": "%s",
                    "Status": 5,
                    "StatusDescription": "Error",
                    "Error": "Transcoder crashed: unsupported codec"
                }
                """.formatted(providerVideoId);
        byte[] payloadBytes = payload.getBytes(StandardCharsets.UTF_8);
        String signature = MockVideoProvider.signMockWebhook(payloadBytes);

        mockMvc.perform(post("/api/v1/webhooks/video")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-BunnyStream-Signature", signature)
                        .content(payloadBytes))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value("PROCESSED_FAILED"));

        var row = jdbcClient.sql("SELECT status, failure_reason FROM video_assets WHERE provider_video_id = :pvid")
                .param("pvid", providerVideoId)
                .query()
                .singleRow();

        assertThat(row.get("status")).isEqualTo("FAILED");
        assertThat(row.get("failure_reason")).isEqualTo("Transcoder crashed: unsupported codec");
    }

    @Test
    @DisplayName("MED-004: Unknown video ID returns 200 OK with UNKNOWN_ASSET (safe ack preventing provider retry storm)")
    void unknownVideoGuidReturns200Gracefully() throws Exception {
        String payload = """
                {
                    "VideoGuid": "00000000-dead-beef-0000-000000000099",
                    "Status": 4
                }
                """;
        byte[] payloadBytes = payload.getBytes(StandardCharsets.UTF_8);
        String signature = MockVideoProvider.signMockWebhook(payloadBytes);

        mockMvc.perform(post("/api/v1/webhooks/video")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-BunnyStream-Signature", signature)
                        .content(payloadBytes))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value("UNKNOWN_ASSET"));
    }
}
