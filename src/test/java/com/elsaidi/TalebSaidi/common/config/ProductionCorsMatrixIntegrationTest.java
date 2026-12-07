package com.elsaidi.TalebSaidi.common.config;

import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Full Spring MVC + Spring Security CORS positive/negative matrix integration test (PROD-CFG-11).
 *
 * <p>Verifies that production-configured HTTPS origins are allowed with credentials, while
 * {@code localhost}, plain HTTP, wildcard/subdomain spoofs, {@code null}, and arbitrary third-party
 * origins are strictly rejected without emitting {@code Access-Control-Allow-Origin} or
 * {@code Access-Control-Allow-Credentials}.</p>
 */
@SpringBootTest
@EnabledIf("isPostgres18Available")
class ProductionCorsMatrixIntegrationTest {

    private static Postgres18TestServer postgres;

    @Autowired
    private WebApplicationContext wac;

    private MockMvc mockMvc;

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
        registry.add("spring.datasource.url", () -> postgres.getJdbcUrl());
        registry.add("spring.datasource.username", () -> postgres.getUsername());
        registry.add("spring.datasource.password", () -> postgres.getPassword());
        registry.add("app.cors.allowed-origins", () -> "https://app.talebsaidi.com,https://admin.talebsaidi.com");
    }

    @BeforeEach
    void setup() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(wac)
                .apply(springSecurity())
                .build();
    }

    @Test
    @DisplayName("Positive CORS preflight and actual request for configured HTTPS production origins")
    void allowedProductionOrigins_receiveCorsHeadersWithCredentials() throws Exception {
        for (String allowed : new String[]{"https://app.talebsaidi.com", "https://admin.talebsaidi.com"}) {
            mockMvc.perform(options("/api/v1/ping")
                            .header(HttpHeaders.ORIGIN, allowed)
                            .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                            .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "Authorization,Content-Type"))
                    .andExpect(status().isOk())
                    .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, allowed))
                    .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true"));

            mockMvc.perform(get("/api/v1/ping")
                            .header(HttpHeaders.ORIGIN, allowed))
                    .andExpect(status().isOk())
                    .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, allowed))
                    .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true"));
        }
    }

    @Test
    @DisplayName("Negative CORS preflight and actual request reject localhost, HTTP, null, and spoofed origins")
    void unauthorizedOrigins_rejectedWithoutAllowOriginOrCredentials() throws Exception {
        String[] forbiddenOrigins = {
                "http://localhost:5173",
                "http://localhost:3000",
                "http://app.talebsaidi.com",
                "https://evil-attacker.com",
                "https://app.talebsaidi.com.evil.com",
                "https://evil-app.talebsaidi.com",
                "null"
        };

        for (String forbidden : forbiddenOrigins) {
            mockMvc.perform(options("/api/v1/ping")
                            .header(HttpHeaders.ORIGIN, forbidden)
                            .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                            .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "Authorization,Content-Type"))
                    .andExpect(status().isForbidden())
                    .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN))
                    .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS));

            mockMvc.perform(get("/api/v1/ping")
                            .header(HttpHeaders.ORIGIN, forbidden))
                    .andExpect(status().isForbidden())
                    .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN))
                    .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS));
        }
    }

    @Test
    @DisplayName("Negative CSRF Origin guard: refresh endpoint rejects localhost and unauthorized Origins")
    void refreshEndpoint_rejectsUnauthorizedOriginHeader() throws Exception {
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .header("X-Requested-With", "XMLHttpRequest")
                        .header(HttpHeaders.ORIGIN, "http://localhost:5173"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN))
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS));

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .header("X-Requested-With", "XMLHttpRequest")
                        .header(HttpHeaders.ORIGIN, "https://evil-attacker.com"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN))
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS));
    }
}
