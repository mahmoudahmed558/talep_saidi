package com.elsaidi.TalebSaidi.identity.application;

import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Iterator;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtTokenServiceTest {

    private static final String SECRET_A = Base64.getEncoder()
            .encodeToString("unit-test-secret-key-number-one-0123456789".getBytes(StandardCharsets.UTF_8));
    private static final String SECRET_B = Base64.getEncoder()
            .encodeToString("unit-test-secret-key-number-two-9876543210".getBytes(StandardCharsets.UTF_8));
    private static final Base64.Encoder ENC = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DEC = Base64.getUrlDecoder();

    private final ObjectMapper mapper = new ObjectMapper();
    private JwtTokenService service;
    private final UUID userId = UUID.randomUUID();
    private final UUID sessionId = UUID.randomUUID();
    private Instant now;

    private static JwtTokenService build(String secret, String issuer, String audience, MockEnvironment env) {
        AppProperties props = new AppProperties();
        AppProperties.JwtProperties jwt = props.getSecurity().getJwt();
        jwt.setSecret(secret);
        jwt.setIssuer(issuer);
        jwt.setAudience(audience);
        jwt.setAccessTokenExpirationMinutes(15);
        return new JwtTokenService(props, env);
    }

    @BeforeEach
    void setUp() {
        service = build(SECRET_A, "taleb-saidi", "taleb-saidi-api", new MockEnvironment());
        now = Instant.parse("2026-11-19T12:00:00Z");
    }

    private String sign(String input, String secretB64) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(Base64.getDecoder().decode(secretB64), "HmacSHA256"));
        return ENC.encodeToString(mac.doFinal(input.getBytes(StandardCharsets.US_ASCII)));
    }

    private String forge(String headerJson, String payloadJson, String secretB64) throws Exception {
        String h = ENC.encodeToString(headerJson.getBytes(StandardCharsets.UTF_8));
        String p = ENC.encodeToString(payloadJson.getBytes(StandardCharsets.UTF_8));
        return h + "." + p + "." + (secretB64 == null ? "" : sign(h + "." + p, secretB64));
    }

    private String payload(String iss, String aud, long iat, long exp) {
        return "{\"iss\":\"" + iss + "\",\"aud\":\"" + aud + "\",\"sub\":\"" + userId + "\",\"role\":\"STUDENT\","
                + "\"sid\":\"" + sessionId + "\",\"iat\":" + iat + ",\"nbf\":" + iat + ",\"exp\":" + exp
                + ",\"jti\":\"" + UUID.randomUUID() + "\"}";
    }

    private static final String HEADER = "{\"alg\":\"HS256\",\"typ\":\"JWT\"}";

    @Test
    @DisplayName("ID-008: Issues a 15-minute token whose claims round-trip through verification")
    void issuesAndVerifiesShortLivedToken() {
        JwtTokenService.IssuedAccessToken issued = service.issue(userId, "STUDENT", sessionId, now);
        assertThat(Duration.between(issued.issuedAt(), issued.expiresAt())).isEqualTo(Duration.ofMinutes(15));

        JwtClaims claims = service.verify(issued.token(), now.plusSeconds(60));
        assertThat(claims.userId()).isEqualTo(userId);
        assertThat(claims.role()).isEqualTo("STUDENT");
        assertThat(claims.sessionId()).isEqualTo(sessionId);
        assertThat(claims.expiresAt()).isEqualTo(issued.expiresAt().truncatedTo(java.time.temporal.ChronoUnit.SECONDS));
        assertThat(issued.toString()).doesNotContain(issued.token());
    }

    @Test
    @DisplayName("ID-008: Payload carries only the minimal claim set (no phone, email, name, password or secrets)")
    void payloadContainsOnlyMinimalClaims() throws Exception {
        String token = service.issue(userId, "TEACHER", sessionId, now).token();
        JsonNode payload = mapper.readTree(DEC.decode(token.split("\\.")[1]));
        Set<String> names = new TreeSet<>();
        for (Iterator<String> it = payload.fieldNames(); it.hasNext(); ) {
            names.add(it.next());
        }
        assertThat(names).containsExactlyInAnyOrder("iss", "aud", "sub", "role", "sid", "iat", "nbf", "exp", "jti");
        assertThat(new String(DEC.decode(token.split("\\.")[1]), StandardCharsets.UTF_8))
                .doesNotContain("phone").doesNotContain("email").doesNotContain("password");
    }

    @Test
    @DisplayName("ID-008: Expired token is rejected after TTL + 30s skew; accepted just inside the window")
    void rejectsExpiredToken() {
        String token = service.issue(userId, "STUDENT", sessionId, now).token();
        assertThat(service.verify(token, now.plus(Duration.ofMinutes(15)).plusSeconds(29))).isNotNull();
        assertThatThrownBy(() -> service.verify(token, now.plus(Duration.ofMinutes(15)).plusSeconds(31)))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.UNAUTHORIZED);
    }

    @Test
    @DisplayName("ID-008: Tampered payload (role escalation) and tampered signature are rejected")
    void rejectsTampering() throws Exception {
        String token = service.issue(userId, "STUDENT", sessionId, now).token();
        String[] p = token.split("\\.");

        String escalated = new String(DEC.decode(p[1]), StandardCharsets.UTF_8).replace("STUDENT", "SUPER_ADMIN");
        String tamperedPayload = p[0] + "." + ENC.encodeToString(escalated.getBytes(StandardCharsets.UTF_8)) + "." + p[2];
        assertThatThrownBy(() -> service.verify(tamperedPayload, now)).isInstanceOf(BusinessException.class);

        String flipped = p[2].substring(0, p[2].length() - 2) + (p[2].endsWith("AA") ? "BB" : "AA");
        assertThatThrownBy(() -> service.verify(p[0] + "." + p[1] + "." + flipped, now))
                .isInstanceOf(BusinessException.class);

        assertThatThrownBy(() -> service.verify(p[0] + "." + p[1] + ".", now)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.verify(p[0] + "." + p[1], now)).isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("ID-008: alg=none and algorithm-confusion headers are rejected even with a valid-looking body")
    void rejectsAlgNoneAndHeaderVariants() throws Exception {
        long iat = now.getEpochSecond();
        String body = payload("taleb-saidi", "taleb-saidi-api", iat, iat + 900);

        assertThatThrownBy(() -> service.verify(forge("{\"alg\":\"none\",\"typ\":\"JWT\"}", body, null), now))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.verify(forge("{\"alg\":\"HS512\",\"typ\":\"JWT\"}", body, SECRET_A), now))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.verify(forge("{\"alg\":\"HS256\",\"typ\":\"JWT\",\"kid\":\"x\"}", body, SECRET_A), now))
                .isInstanceOf(BusinessException.class);
        // sanity: the same body with the pinned header and right key is accepted
        assertThat(service.verify(forge(HEADER, body, SECRET_A), now)).isNotNull();
    }

    @Test
    @DisplayName("ID-008: Wrong issuer, wrong audience, wrong signing key and future iat are rejected")
    void rejectsWrongIssuerAudienceKeyAndFutureIat() throws Exception {
        long iat = now.getEpochSecond();
        assertThatThrownBy(() -> service.verify(forge(HEADER, payload("evil", "taleb-saidi-api", iat, iat + 900), SECRET_A), now))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.verify(forge(HEADER, payload("taleb-saidi", "other-api", iat, iat + 900), SECRET_A), now))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.verify(forge(HEADER, payload("taleb-saidi", "taleb-saidi-api", iat, iat + 900), SECRET_B), now))
                .isInstanceOf(BusinessException.class);
        long future = now.plus(Duration.ofHours(1)).getEpochSecond();
        assertThatThrownBy(() -> service.verify(forge(HEADER, payload("taleb-saidi", "taleb-saidi-api", future, future + 900), SECRET_A), now))
                .isInstanceOf(BusinessException.class);

        JwtTokenService other = build(SECRET_A, "taleb-saidi", "different-audience", new MockEnvironment());
        String foreign = other.issue(userId, "STUDENT", sessionId, now).token();
        assertThatThrownBy(() -> service.verify(foreign, now)).isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("ID-008: Null, blank, garbage and oversized tokens fail closed with a generic error")
    void rejectsGarbage() {
        for (String bad : new String[]{null, "", "   ", "a.b", "a.b.c", "....", "x".repeat(5000)}) {
            assertThatThrownBy(() -> service.verify(bad, now))
                    .isInstanceOf(BusinessException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.UNAUTHORIZED);
        }
    }

    @Test
    @DisplayName("ID-008: Weak/invalid signing keys and the dev default under the prod profile are refused at startup")
    void refusesWeakOrDevDefaultKeys() {
        String shortKey = Base64.getEncoder().encodeToString("too-short".getBytes(StandardCharsets.UTF_8));
        assertThatThrownBy(() -> build(shortKey, "i", "a", new MockEnvironment()))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> build("***not-base64***", "i", "a", new MockEnvironment()))
                .isInstanceOf(IllegalStateException.class);

        MockEnvironment prod = new MockEnvironment();
        prod.setActiveProfiles("prod");
        assertThatThrownBy(() -> build(JwtTokenService.DEV_DEFAULT_SECRET, "i", "a", prod))
                .isInstanceOf(IllegalStateException.class);
        assertThat(build(SECRET_A, "i", "a", prod)).isNotNull();
        assertThat(build(JwtTokenService.DEV_DEFAULT_SECRET, "i", "a", new MockEnvironment())).isNotNull();
    }
}
