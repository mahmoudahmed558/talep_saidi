package com.elsaidi.TalebSaidi.identity.api;

import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.identity.application.JwtTokenService;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.GradeLevel;
import com.elsaidi.TalebSaidi.identity.domain.User;
import com.elsaidi.TalebSaidi.identity.infrastructure.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@EnabledIf("isPostgres18Available")
class TokenLifecycleApiIntegrationTest {

    private static final String COOKIE = "refresh_token";
    private static Postgres18TestServer postgres;

    @Autowired private WebApplicationContext webApplicationContext;
    @Autowired private UserLifecycleService userLifecycleService;
    @Autowired private UserRepository userRepository;
    @Autowired private PasswordHashService passwordHashService;
    @Autowired private JwtTokenService jwtTokenService;
    @Autowired private JdbcTemplate jdbc;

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
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
    }

    private record Session(UUID userId, String phone, String pass, String accessToken, String refresh, MvcResult login) {
    }

    private Session newSession(String phone) throws Exception {
        String pass = "Sess!onPass#2026";
        UserAccountView u = userLifecycleService.createStudentAccount(phone, null, passwordHashService.hash(pass),
                "طالب الجلسات", GradeLevel.SEC_3, "أسيوط", null, true);
        return login(u.id(), phone, pass);
    }

    private Session login(UUID userId, String phone, String pass) throws Exception {
        MvcResult r = mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(phone, pass))))
                .andExpect(status().isOk()).andReturn();
        JsonNode body = objectMapper.readTree(r.getResponse().getContentAsString());
        return new Session(userId, phone, pass, body.at("/data/accessToken/accessToken").asText(),
                cookieValue(r), r);
    }

    private static String cookieValue(MvcResult r) {
        String header = r.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        assertThat(header).isNotNull();
        String prefix = COOKIE + "=";
        int start = header.indexOf(prefix) + prefix.length();
        return header.substring(start, header.indexOf(';', start));
    }

    private MvcResult refresh(String token) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/refresh").header("X-Requested-With", "XMLHttpRequest")
                .cookie(new Cookie(COOKIE, token))).andReturn();
    }

    private static String sha256(String v) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(v.getBytes(StandardCharsets.UTF_8)));
    }

    private int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }

    @Test
    @DisplayName("ID-008/009: Login returns a Bearer access token + HttpOnly Secure SameSite=Strict cookie; DB stores only the hash")
    void loginIssuesTokensAndCookieWithSecureFlags() throws Exception {
        Session s = newSession("01012340701");
        String setCookie = s.login().getResponse().getHeader(HttpHeaders.SET_COOKIE);
        assertThat(setCookie).contains("HttpOnly").contains("Secure").contains("SameSite=Strict")
                .contains("Path=/api/v1/auth").contains("Max-Age=");
        assertThat(s.login().getResponse().getContentAsString()).doesNotContain(s.refresh());
        assertThat(s.login().getResponse().getHeader(HttpHeaders.CACHE_CONTROL)).isEqualTo("no-store");

        JsonNode body = objectMapper.readTree(s.login().getResponse().getContentAsString());
        assertThat(body.at("/data/accessToken/tokenType").asText()).isEqualTo("Bearer");
        assertThat(body.at("/data/accessToken/expiresInSeconds").asLong()).isBetween(890L, 900L);

        assertThat(s.refresh()).hasSizeGreaterThanOrEqualTo(40);
        assertThat(count("SELECT count(*) FROM refresh_tokens WHERE token_hash = ?", sha256(s.refresh()))).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM refresh_tokens WHERE token_hash = ?", s.refresh())).isZero();
    }

    @Test
    @DisplayName("ID-009: Refresh rotates the token once; the old token is invalid, replay revokes the family and the session")
    void rotationAndReuseDetectionRevokeFamily() throws Exception {
        Session s = newSession("01012340702");

        MvcResult r1 = refresh(s.refresh());
        assertThat(r1.getResponse().getStatus()).isEqualTo(200);
        String second = cookieValue(r1);
        assertThat(second).isNotEqualTo(s.refresh());
        JsonNode b1 = objectMapper.readTree(r1.getResponse().getContentAsString());
        assertThat(b1.at("/data/accessToken/accessToken").asText()).isNotBlank();
        assertThat(r1.getResponse().getContentAsString()).doesNotContain(second);
        assertThat(count("SELECT count(*) FROM refresh_tokens WHERE token_hash = ? AND used_at IS NOT NULL",
                sha256(s.refresh()))).isEqualTo(1);

        // the rotated token works once more
        MvcResult r2 = refresh(second);
        assertThat(r2.getResponse().getStatus()).isEqualTo(200);
        String third = cookieValue(r2);

        // replay of an already-used token -> 401, whole family revoked, session cleared
        MvcResult replay = refresh(s.refresh());
        assertThat(replay.getResponse().getStatus()).isEqualTo(401);
        assertThat(replay.getResponse().getHeader(HttpHeaders.SET_COOKIE)).contains("Max-Age=0");
        assertThat(count("SELECT count(*) FROM refresh_tokens WHERE user_id = ? AND revoked_at IS NULL AND used_at IS NULL",
                s.userId())).isZero();
        assertThat(userRepository.findById(s.userId()).orElseThrow().getActiveSessionId()).isNull();

        // even the legitimately newest token is dead now
        assertThat(refresh(third).getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    @DisplayName("ID-009: 10 concurrent refreshes of one token -> exactly one wins, nobody keeps a live token afterwards")
    void concurrentReuseRaceHasSingleWinner() throws Exception {
        Session s = newSession("01012340703");
        int threads = 10;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        AtomicInteger ok = new AtomicInteger();
        AtomicInteger denied = new AtomicInteger();
        java.util.List<Future<?>> futures = new java.util.ArrayList<>();
        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                try {
                    go.await();
                    int code = refresh(s.refresh()).getResponse().getStatus();
                    if (code == 200) ok.incrementAndGet();
                    else if (code == 401) denied.incrementAndGet();
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }));
        }
        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        go.countDown();
        for (Future<?> f : futures) f.get(30, TimeUnit.SECONDS);
        pool.shutdownNow();

        assertThat(ok.get()).isEqualTo(1);
        assertThat(denied.get()).isEqualTo(9);
        assertThat(count("SELECT count(*) FROM refresh_tokens WHERE user_id = ? AND revoked_at IS NULL AND used_at IS NULL",
                s.userId())).isZero();
    }

    @Test
    @DisplayName("ID-009: Expired, unknown, malformed and missing refresh cookies are rejected with 401")
    void expiredUnknownAndMissingRefreshRejected() throws Exception {
        Session s = newSession("01012340704");
        jdbc.update("UPDATE refresh_tokens SET expires_at = now() - interval '1 minute' WHERE token_hash = ?",
                sha256(s.refresh()));
        MvcResult expired = refresh(s.refresh());
        assertThat(expired.getResponse().getStatus()).isEqualTo(401);
        assertThat(expired.getResponse().getContentAsString()).contains("SEC-005");

        assertThat(refresh("A".repeat(43)).getResponse().getStatus()).isEqualTo(401);
        assertThat(refresh("short").getResponse().getStatus()).isEqualTo(401);
        mockMvc.perform(post("/api/v1/auth/refresh").header("X-Requested-With", "XMLHttpRequest"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("ID-009: CSRF guard - refresh needs the custom header and an allow-listed Origin")
    void refreshCsrfGuard() throws Exception {
        Session s = newSession("01012340705");
        mockMvc.perform(post("/api/v1/auth/refresh").cookie(new Cookie(COOKIE, s.refresh())))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("SEC-002"));
        mockMvc.perform(post("/api/v1/auth/refresh").header("X-Requested-With", "XMLHttpRequest")
                        .header("Origin", "https://evil.example").cookie(new Cookie(COOKIE, s.refresh())))
                .andExpect(status().isForbidden());
        // a blocked CSRF attempt must not burn the legitimate token
        MvcResult ok = mockMvc.perform(post("/api/v1/auth/refresh").header("X-Requested-With", "XMLHttpRequest")
                        .header("Origin", "http://localhost:5173").cookie(new Cookie(COOKIE, s.refresh())))
                .andExpect(status().isOk()).andReturn();
        assertThat(cookieValue(ok)).isNotEqualTo(s.refresh());
    }

    @Test
    @DisplayName("ID-009/D-013: A new login revokes the previous session's refresh token (old device rejected)")
    void newLoginKillsPreviousRefreshToken() throws Exception {
        Session first = newSession("01012340706");
        Session second = login(first.userId(), first.phone(), first.pass());
        assertThat(refresh(first.refresh()).getResponse().getStatus()).isEqualTo(401);
        assertThat(refresh(second.refresh()).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    @DisplayName("ID-009: Logout by cookie revokes tokens (CSRF-guarded); revoked token can no longer refresh; repeat is idempotent")
    void logoutByCookieRevokesRefresh() throws Exception {
        Session s = newSession("01012340707");
        mockMvc.perform(post("/api/v1/auth/logout").cookie(new Cookie(COOKIE, s.refresh())))
                .andExpect(status().isForbidden());
        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post("/api/v1/auth/logout").header("X-Requested-With", "XMLHttpRequest")
                            .cookie(new Cookie(COOKIE, s.refresh())))
                    .andExpect(status().isOk());
        }
        assertThat(refresh(s.refresh()).getResponse().getStatus()).isEqualTo(401);
        assertThat(userRepository.findById(s.userId()).orElseThrow().getActiveSessionId()).isNull();
    }

    @Test
    @DisplayName("ID-008: Filter - protected route needs a valid bearer token; tampered/expired/foreign tokens get 401")
    void bearerFilterProtectsRoutes() throws Exception {
        Session s = newSession("01012340708");
        String body = objectMapper.writeValueAsString(new ChangePasswordRequest("wrong-current", "AnotherPass#2026"));

        mockMvc.perform(post("/api/v1/auth/change-password").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("SEC-001"));

        String tampered = s.accessToken().substring(0, s.accessToken().length() - 3) + "abc";
        mockMvc.perform(post("/api/v1/auth/change-password").header("Authorization", "Bearer " + tampered)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());

        String expired = jwtTokenService.issue(s.userId(), "STUDENT", UUID.randomUUID(),
                Instant.now().minus(Duration.ofHours(2))).token();
        mockMvc.perform(post("/api/v1/auth/change-password").header("Authorization", "Bearer " + expired)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());

        // valid token passes the filter and reaches the service (wrong current password -> 401 SEC-004, not SEC-001)
        mockMvc.perform(post("/api/v1/auth/change-password").header("Authorization", "Bearer " + s.accessToken())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("SEC-004"));
    }

    @Test
    @DisplayName("ID-006: Logout identity comes from the token only - no token and no cookie is a harmless no-op")
    void logoutCannotTargetOtherUsers() throws Exception {
        Session victim = newSession("01012340709");
        mockMvc.perform(post("/api/v1/auth/logout").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"" + victim.userId() + "\"}"))
                .andExpect(status().isOk());
        User still = userRepository.findById(victim.userId()).orElseThrow();
        assertThat(still.getActiveSessionId()).isNotNull();
    }
}
