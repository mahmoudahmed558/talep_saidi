package com.elsaidi.TalebSaidi.identity.application;

import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Short-lived HS256 access token issuer/verifier (ID-008, D-020).
 * <p>
 * Hardening:
 * <ul>
 *     <li>Header is pinned: the decoded header must equal {@code {"alg":"HS256","typ":"JWT"}} byte-for-byte, which
 *         rejects {@code alg=none}, algorithm confusion and header injection.</li>
 *     <li>Signature compared in constant time; issuer, audience, {@code nbf}/{@code iat}/{@code exp} enforced
 *         (30s clock skew).</li>
 *     <li>Claims limited to {@code iss, aud, sub, role, sid, iat, nbf, exp, jti}: no phone, email, name or secrets.</li>
 *     <li>Signing key is externalized ({@code JWT_SECRET}, base64, >= 32 bytes). The shipped development default is
 *         refused when the {@code prod} profile is active.</li>
 * </ul>
 */
@Service
public class JwtTokenService {

    static final String DEV_DEFAULT_SECRET =
            "dGFsZWJfc2FpZGlfZGV2X3NlY3JldF9rZXlfZm9yX2p3dF90b2tlbl9nZW5lcmF0aW9uXzIwMjY=";

    private static final String HEADER_JSON = "{\"alg\":\"HS256\",\"typ\":\"JWT\"}";
    private static final String HMAC = "HmacSHA256";
    private static final int MAX_TOKEN_LENGTH = 2048;
    private static final Duration CLOCK_SKEW = Duration.ofSeconds(30);
    private static final Base64.Encoder B64_ENC = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder B64_DEC = Base64.getUrlDecoder();

    private final ObjectMapper mapper = new ObjectMapper();
    private final SecretKeySpec signingKey;
    private final String issuer;
    private final String audience;
    private final Duration accessTtl;

    @Autowired
    public JwtTokenService(AppProperties appProperties, Environment environment) {
        AppProperties.JwtProperties jwt = appProperties.getSecurity().getJwt();
        String secret = jwt.getSecret();
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("app.security.jwt.secret must be configured");
        }
        byte[] keyBytes;
        try {
            keyBytes = Base64.getDecoder().decode(secret.trim());
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException("app.security.jwt.secret must be Base64 encoded");
        }
        if (keyBytes.length < 32) {
            throw new IllegalStateException("app.security.jwt.secret must decode to at least 32 bytes (256 bits)");
        }
        if (environment != null && environment.acceptsProfiles(Profiles.of("prod"))
                && DEV_DEFAULT_SECRET.equals(secret.trim())) {
            throw new IllegalStateException("The development JWT secret must not be used with the prod profile");
        }
        this.signingKey = new SecretKeySpec(keyBytes, HMAC);
        this.issuer = jwt.getIssuer();
        this.audience = jwt.getAudience();
        this.accessTtl = Duration.ofMinutes(Math.max(1, jwt.getAccessTokenExpirationMinutes()));
    }

    public Duration getAccessTokenTtl() {
        return accessTtl;
    }

    public record IssuedAccessToken(String token, Instant issuedAt, Instant expiresAt) {
        @Override
        public String toString() {
            return "IssuedAccessToken{token='******', expiresAt=" + expiresAt + '}';
        }
    }

    public IssuedAccessToken issue(UUID userId, String role, UUID sessionId, Instant now) {
        Objects.requireNonNull(userId, "userId must not be null");
        Objects.requireNonNull(sessionId, "sessionId must not be null");
        Objects.requireNonNull(now, "now must not be null");
        if (role == null || role.isBlank()) {
            throw new IllegalArgumentException("role must not be blank");
        }
        Instant exp = now.plus(accessTtl);
        Map<String, Object> claims = new LinkedHashMap<>();
        claims.put("iss", issuer);
        claims.put("aud", audience);
        claims.put("sub", userId.toString());
        claims.put("role", role);
        claims.put("sid", sessionId.toString());
        claims.put("iat", now.getEpochSecond());
        claims.put("nbf", now.getEpochSecond());
        claims.put("exp", exp.getEpochSecond());
        claims.put("jti", UUID.randomUUID().toString());
        try {
            String header = B64_ENC.encodeToString(HEADER_JSON.getBytes(StandardCharsets.UTF_8));
            String payload = B64_ENC.encodeToString(mapper.writeValueAsBytes(claims));
            String signingInput = header + "." + payload;
            return new IssuedAccessToken(signingInput + "." + sign(signingInput), now, exp);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to issue access token", ex);
        }
    }

    /**
     * Verifies signature and claims. Any failure yields a generic {@link ErrorCode#UNAUTHORIZED}
     * so callers cannot distinguish tampering from expiry.
     */
    public JwtClaims verify(String token, Instant now) {
        JwtClaims claims = tryVerify(token, now);
        if (claims == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "Invalid or expired access token");
        }
        return claims;
    }

    private JwtClaims tryVerify(String token, Instant now) {
        try {
            if (token == null || token.isEmpty() || token.length() > MAX_TOKEN_LENGTH || now == null) {
                return null;
            }
            String[] parts = token.split("\\.", -1);
            if (parts.length != 3 || parts[0].isEmpty() || parts[1].isEmpty() || parts[2].isEmpty()) {
                return null;
            }
            String header = new String(B64_DEC.decode(parts[0]), StandardCharsets.UTF_8);
            if (!HEADER_JSON.equals(header)) {
                return null;
            }
            byte[] expectedSig = sign(parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII);
            byte[] actualSig = parts[2].getBytes(StandardCharsets.US_ASCII);
            if (!MessageDigest.isEqual(expectedSig, actualSig)) {
                return null;
            }

            Map<String, Object> m = mapper.readValue(B64_DEC.decode(parts[1]), new TypeReference<Map<String, Object>>() {
            });
            if (!issuer.equals(m.get("iss")) || !audience.equals(m.get("aud"))) {
                return null;
            }
            Instant iat = Instant.ofEpochSecond(((Number) m.get("iat")).longValue());
            Instant nbf = Instant.ofEpochSecond(((Number) m.get("nbf")).longValue());
            Instant exp = Instant.ofEpochSecond(((Number) m.get("exp")).longValue());
            if (now.isAfter(exp.plus(CLOCK_SKEW))) {
                return null;
            }
            if (now.plus(CLOCK_SKEW).isBefore(nbf) || now.plus(CLOCK_SKEW).isBefore(iat)) {
                return null;
            }
            String role = (String) m.get("role");
            String jti = (String) m.get("jti");
            if (role == null || role.isBlank() || jti == null || jti.isBlank()) {
                return null;
            }
            return new JwtClaims(
                    UUID.fromString((String) m.get("sub")),
                    role,
                    UUID.fromString((String) m.get("sid")),
                    jti,
                    iat,
                    exp);
        } catch (Exception ex) {
            return null;
        }
    }

    private String sign(String signingInput) throws GeneralSecurityException {
        Mac mac = Mac.getInstance(HMAC);
        mac.init(signingKey);
        return B64_ENC.encodeToString(mac.doFinal(signingInput.getBytes(StandardCharsets.US_ASCII)));
    }
}
