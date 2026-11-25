package com.elsaidi.TalebSaidi.quality;

import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.common.testsupport.RedisTestServer;
import com.elsaidi.TalebSaidi.identity.api.LoginRequest;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.GradeLevel;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.output.ValidateResult;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Clean-Environment PostgreSQL 18 + Redis Testcontainers & Fail-Open Verification (QA-002).
 *
 * <p>Verifies that integration tests provision a completely isolated ephemeral PostgreSQL 18 database
 * (never touching a developer's local database), apply and validate all Flyway migrations (V001..V016),
 * connect to a containerized/ephemeral Redis 7 instance when available, and degrade gracefully to
 * PostgreSQL when Redis is unreachable without throwing 5xx errors.</p>
 */
@SpringBootTest
@EnabledIf("isPostgres18Available")
@DisplayName("QA-002: Clean-Environment PostgreSQL 18, Flyway Validation & Redis Testcontainers Suite")
class CleanEnvironmentAndRedisTestcontainersIntegrationTest {

    private static Postgres18TestServer postgres;

    @Autowired private WebApplicationContext webApplicationContext;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private UserLifecycleService userLifecycleService;
    @Autowired private PasswordHashService passwordHashService;

    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper();

    static boolean isPostgres18Available() {
        return Postgres18TestServer.isAvailable();
    }

    static boolean isRedisAvailable() {
        return RedisTestServer.isLocalOrDockerRedisAvailable();
    }

    @BeforeAll
    static void startInfrastructure() {
        postgres = Postgres18TestServer.start();
    }

    @AfterAll
    static void stopInfrastructure() {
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
        // Intentionally point default Spring context Redis to an unused ephemeral port to prove Fail-Open safety
        // when a developer environment has no local Redis running; live Redis container is verified explicitly below.
        registry.add("spring.data.redis.host", () -> "127.0.0.1");
        registry.add("spring.data.redis.port", () -> 6399);
    }

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    @Test
    @DisplayName("QA-002: Ephemeral PostgreSQL 18 database is isolated from developer DB and passes Flyway V001..V016 checksum validation")
    void ephemeralPostgres18Database_isIsolatedAndPassesFlywayValidate() {
        String currentDb = jdbcTemplate.queryForObject("SELECT current_database()", String.class);
        Integer pgVersion = jdbcTemplate.queryForObject("SHOW server_version_num", Integer.class);

        assertThat(currentDb)
                .as("Integration test MUST run on an isolated ephemeral database, never developer 'lms' or 'postgres'")
                .startsWith("taleb_test_");
        assertThat(pgVersion).isGreaterThanOrEqualTo(180000);

        Flyway flyway = Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .load();
        ValidateResult validation = flyway.validateWithResult();
        assertThat(validation.validationSuccessful)
                .as("All applied Flyway migrations V001..V016 must pass strict checksum & order validation")
                .isTrue();
    }

    @Test
    @DisplayName("QA-002 & ARC-009: Auth sessions, public catalog, and platform lookups succeed cleanly via PostgreSQL fallback even when Redis is unreachable")
    void applicationFlows_succeedGracefullyWithout5xxWhenRedisIsDown() throws Exception {
        String suffix = String.valueOf(Math.abs(UUID.randomUUID().hashCode() % 800000) + 100000);
        String phone = "01012" + suffix;
        String pass = "CleanEnv#2026";
        userLifecycleService.createStudentAccount(
                phone, "qa002-" + suffix + "@test.com", passwordHashService.hash(pass),
                "طالب بيئة نظيفة", GradeLevel.SEC_3, "قنا", null, true);

        MvcResult loginRes = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(phone, pass))))
                .andExpect(status().isOk())
                .andReturn();
        String token = objectMapper.readTree(loginRes.getResponse().getContentAsString())
                .at("/data/accessToken/accessToken").asText();

        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.role").value("STUDENT"));

        mockMvc.perform(get("/api/v1/courses"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        mockMvc.perform(get("/api/v1/public/lookups?category=GOVERNORATE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));
    }

    @Test
    @EnabledIf("isRedisAvailable")
    @DisplayName("QA-002: Testcontainers / Ephemeral Redis 7 executes isolated namespaced operations and cleans up keys")
    void redisTestServer_executesIsolatedNamespacedRoundTripAndCleanup() {
        try (RedisTestServer redis = RedisTestServer.start()) {
            LettuceConnectionFactory cf = new LettuceConnectionFactory(
                    new RedisStandaloneConfiguration(redis.getHost(), redis.getPort()));
            cf.afterPropertiesSet();
            try {
                StringRedisTemplate tpl = new StringRedisTemplate(cf);
                String key = "taleb:test:qa002:" + UUID.randomUUID();
                tpl.opsForValue().set(key, "ok", Duration.ofSeconds(30));
                assertThat(tpl.opsForValue().get(key)).isEqualTo("ok");
                tpl.delete(key);
                assertThat(tpl.opsForValue().get(key)).isNull();
            } finally {
                cf.destroy();
            }
        }
    }
}
