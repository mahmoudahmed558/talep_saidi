package com.elsaidi.TalebSaidi.common.security;

import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.common.observability.SensitiveLogMasker;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.identity.application.JwtTokenService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Full Spring Security + Actuator integration proof of dedicated least-privilege Prometheus
 * service identity, secret-file rotation, role isolation, and zero token leakage (PROD-CFG-09).
 */
@SpringBootTest
@EnabledIf("isPostgres18Available")
class PrometheusScrapeAuthIntegrationTest {

    private static final String INITIAL_TOKEN = "PromSvcTok_Init_9qW8!eR7#tY6$uI5%oP4^aS3&dF2*gH1";
    private static final String ROTATED_TOKEN = "PromSvcTok_Rot2_1zX2!cV3#bN4$mK5%jH6^gF7&dS8*aQ9";

    private static Postgres18TestServer postgres;
    private static Path tokenSecretFile;

    @Autowired
    private WebApplicationContext wac;

    @Autowired
    private JwtTokenService jwtTokenService;

    @Autowired
    private AppProperties appProperties;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private MockMvc mockMvc;

    static boolean isPostgres18Available() {
        return Postgres18TestServer.isAvailable();
    }

    @BeforeAll
    static void startPostgresAndSecretFile() throws Exception {
        postgres = Postgres18TestServer.start();
        tokenSecretFile = Files.createTempFile("wave-c2-prom-secret-", ".tok");
        Files.writeString(tokenSecretFile, INITIAL_TOKEN + "\n", StandardCharsets.UTF_8);
    }

    @AfterAll
    static void cleanup() throws Exception {
        if (postgres != null) {
            postgres.close();
        }
        if (tokenSecretFile != null) {
            Files.deleteIfExists(tokenSecretFile);
        }
    }

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> postgres.getJdbcUrl());
        registry.add("spring.datasource.username", () -> postgres.getUsername());
        registry.add("spring.datasource.password", () -> postgres.getPassword());
        registry.add("app.observability.prometheus-scrape-token-file", () -> tokenSecretFile.toAbsolutePath().toString());
        registry.add("app.observability.prometheus-scrape-token", () -> "");
    }

    @BeforeEach
    void setup() throws Exception {
        Files.writeString(tokenSecretFile, INITIAL_TOKEN + "\n", StandardCharsets.UTF_8);
        Files.setLastModifiedTime(tokenSecretFile, FileTime.from(Instant.now().plusSeconds(1)));
        this.mockMvc = MockMvcBuilders.webAppContextSetup(wac)
                .apply(springSecurity())
                .build();
    }

    @Test
    @DisplayName("Positive: dedicated Prometheus service token scrapes /actuator/prometheus with 200 OK")
    void dedicatedServiceToken_scrapesPrometheusMetricsSuccessfully() throws Exception {
        mockMvc.perform(get("/actuator/prometheus")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + INITIAL_TOKEN))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("jvm_memory_used_bytes")));
    }

    @Test
    @DisplayName("Positive: rotating mounted secret file takes effect immediately without restart")
    void secretFileRotation_switchesActiveScraperTokenWithoutRestart() throws Exception {
        mockMvc.perform(get("/actuator/prometheus")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + INITIAL_TOKEN))
                .andExpect(status().isOk());

        // Rotate secret file on disk with bumped modification timestamp
        Files.writeString(tokenSecretFile, ROTATED_TOKEN + "\n", StandardCharsets.UTF_8);
        Files.setLastModifiedTime(tokenSecretFile, FileTime.from(Instant.now().plusSeconds(5)));

        // Old token is immediately rejected (401)
        mockMvc.perform(get("/actuator/prometheus")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + INITIAL_TOKEN))
                .andExpect(status().isUnauthorized());

        // New rotated token immediately succeeds (200)
        mockMvc.perform(get("/actuator/prometheus")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ROTATED_TOKEN))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("jvm_memory_used_bytes")));
    }

    @Test
    @DisplayName("Negative: unauthenticated and invalid-token requests to /actuator/prometheus return 401")
    void unauthenticatedOrWrongToken_rejectedWith401() throws Exception {
        mockMvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/actuator/prometheus")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer wrong-invalid-token-1234567890"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Negative: authenticated personal user JWTs (STUDENT, TEACHER, SUPPORT, and even SUPER_ADMIN) are rejected on /actuator/prometheus with 403")
    void humanRoleJwtsIncludingSuperAdmin_rejectedOnPrometheusEndpointWith403() throws Exception {
        Instant now = Instant.now();
        int idx = 1;
        for (String role : new String[]{
                PlatformRoles.STUDENT,
                PlatformRoles.TEACHER,
                PlatformRoles.SUPPORT,
                PlatformRoles.SUPER_ADMIN
        }) {
            UUID userId = UUID.randomUUID();
            UUID sessionId = UUID.randomUUID();
            String phone = "+2010888000" + idx;
            String email = "promtest" + idx + "@test.local";
            idx++;
            jdbcTemplate.update(
                    "INSERT INTO users (id, phone, email, password_hash, full_name, role, status, phone_verified_at, failed_login_count, active_session_id) "
                            + "VALUES (?, ?, ?, '$2a$12$dummyhashdummyhashdummyhashdummyhashdummyhashdummyha', ?, ?, 'ACTIVE', now(), 0, ?)",
                    userId, phone, email, "Prom Role Test " + role, role, sessionId);

            String jwt = jwtTokenService.issue(userId, role, sessionId, now).token();
            // Confirm the JWT is genuinely authenticated on /api/v1/auth/me (200)
            mockMvc.perform(get("/api/v1/auth/me")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwt))
                    .andExpect(status().isOk());
            // Confirm the authenticated human role — including SUPER_ADMIN — is strictly forbidden (403) on /actuator/prometheus
            mockMvc.perform(get("/actuator/prometheus")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwt))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    @DisplayName("Negative: Prometheus scraper service token is strictly metrics-read-only and cannot access admin, auth, or other actuator endpoints")
    void scraperToken_cannotAccessAnyNonPrometheusEndpoint() throws Exception {
        for (String path : new String[]{
                "/actuator/metrics",
                "/actuator/info",
                "/api/v1/admin/health/dashboard",
                "/api/v1/auth/me"
        }) {
            mockMvc.perform(get(path)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + INITIAL_TOKEN))
                    .andExpect(status().isUnauthorized());
        }
    }

    @Test
    @DisplayName("Zero token leakage: ObservabilityProperties.toString() and SensitiveLogMasker never expose scraper token")
    void scraperToken_redactedInToStringAndLogMasker() {
        assertThat(appProperties.getObservability().toString()).doesNotContain(INITIAL_TOKEN);
        String masked = SensitiveLogMasker.mask("Authorization: Bearer " + INITIAL_TOKEN + " failed");
        assertThat(masked).doesNotContain(INITIAL_TOKEN);
    }
}
