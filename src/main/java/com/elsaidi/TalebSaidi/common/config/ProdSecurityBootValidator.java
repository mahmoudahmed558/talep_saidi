package com.elsaidi.TalebSaidi.common.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Fail-fast production security configuration validator active strictly under
 * {@code @Profile("prod & !migrate")} (PROD-CFG-06).
 *
 * <p>Enforces before the HTTP server accepts any traffic:
 * <ol>
 *   <li>All 8 core cryptographic secrets (JWT signing key, device fingerprint pepper, OTP HMAC,
 *       video watermark HMAC, media HMAC, activation-code HMAC, activation export AES-256 key,
 *       and attachment download HMAC) are non-blank, non-default, non-placeholder, >= 256 bits,
 *       sufficiently diverse, and strictly distinct from one another (zero cross-function reuse).</li>
 *   <li>{@code REFRESH_COOKIE_SECURE=true}, valid {@code SameSite} policy, and {@code bcrypt-strength >= 12}.</li>
 *   <li>Production OTP provider is {@code http} (never {@code mock}) with a real HTTPS endpoint and API key.</li>
 *   <li>Production Video provider is {@code bunny} (never {@code mock} or {@code local}) with distinct API
 *       and Token Auth keys.</li>
 *   <li>Optional external features (Cloudflare Turnstile CAPTCHA, AI Vision Question Import, Bunny read-only key)
 *       are NOT forced when disabled/unused, but are strictly validated when explicitly enabled.</li>
 *   <li>Zero secret leakage: raw secret values are never logged or embedded in exception messages.</li>
 * </ol></p>
 */
@Slf4j
@Component
@Profile("prod & !migrate")
@RequiredArgsConstructor
public class ProdSecurityBootValidator implements InitializingBean {

    private static final int MIN_CORE_SECRET_BYTES = 32;
    private static final int MIN_CORE_DISTINCT_CHARS = 10;
    private static final int MIN_EXTERNAL_API_KEY_LENGTH = 16;
    private static final int MIN_EXTERNAL_DISTINCT_CHARS = 8;
    private static final int MIN_BCRYPT_STRENGTH = 12;
    private static final int MAX_BCRYPT_STRENGTH = 31;

    private static final Set<String> FORBIDDEN_DEV_DEFAULTS = Set.of(
            "dGFsZWJfc2FpZGlfZGV2X3NlY3JldF9rZXlfZm9yX2p3dF90b2tlbl9nZW5lcmF0aW9uXzIwMjY=",
            "taleb_saidi_device_fp_pepper_2026_v1",
            "taleb_saidi_otp_hmac_secret_2026_v1",
            "taleb_saidi_watermark_hmac_secret_2026_v1",
            "taleb_saidi_local_video_hmac_secret_2026_v1",
            "taleb_saidi_media_image_hmac_secret_2026_v1",
            "taleb_saidi_activation_code_hmac_secret_2026_v1",
            "taleb_saidi_activation_export_aes_secret_2026_v1",
            "taleb_saidi_attachment_download_hmac_secret_2026_v1",
            "sandbox-api-key"
    );

    private static final List<String> FORBIDDEN_PLACEHOLDER_MARKERS = List.of(
            "change_me",
            "<change_me",
            "replace_",
            "<your_",
            "taleb_saidi_",
            "sandbox-",
            "dev_secret",
            "test_secret",
            "placeholder"
    );

    private static final HexFormat HEX = HexFormat.of();

    private final AppProperties appProperties;

    @Override
    public void afterPropertiesSet() {
        validate(appProperties);
    }

    public void validate(AppProperties props) {
        List<String> violations = collectViolations(props);
        if (!violations.isEmpty()) {
            String summary = String.join("; ", violations);
            log.error("[PROD_SECURITY_BOOT] Refusing to start in 'prod' profile due to {} security configuration violation(s): {}",
                    violations.size(), summary);
            throw new IllegalStateException(
                    "Production security boot validation failed (" + violations.size() + " violation(s)): " + summary);
        }
        log.info("[PROD_SECURITY_BOOT] Production security configuration validation PASSED "
                + "(8 distinct >=256-bit crypto secrets verified, REFRESH_COOKIE_SECURE=true, "
                + "bcryptStrength={}, OTP_PROVIDER=http, VIDEO_PROVIDER=bunny, corsOrigins={}).",
                props.getSecurity().getPassword().getBcryptStrength(),
                props.getCors().getAllowedOrigins().size());
    }

    public List<String> collectViolations(AppProperties props) {
        List<String> violations = new ArrayList<>();
        if (props == null) {
            violations.add("app properties must not be null");
            return violations;
        }

        // Track SHA-256 fingerprints of core secret values (never raw values) to detect cross-function reuse
        Map<String, String> seenSecretFingerprints = new LinkedHashMap<>();

        // 1. Core cryptographic secrets (8 distinct functions)
        validateBase64JwtSecret(
                "app.security.jwt.secret (JWT_SECRET)",
                props.getSecurity().getJwt().getSecret(),
                seenSecretFingerprints,
                violations);

        validateCoreUtf8Secret(
                "app.security.device.fingerprint-pepper (DEVICE_FINGERPRINT_PEPPER)",
                props.getSecurity().getDevice().getFingerprintPepper(),
                seenSecretFingerprints,
                violations);

        validateCoreUtf8Secret(
                "app.otp.hmac-secret (OTP_HMAC_SECRET)",
                props.getOtp().getHmacSecret(),
                seenSecretFingerprints,
                violations);

        validateCoreUtf8Secret(
                "app.video.watermark-hmac-secret (VIDEO_WATERMARK_HMAC_SECRET)",
                props.getVideo().getWatermarkHmacSecret(),
                seenSecretFingerprints,
                violations);

        validateCoreUtf8Secret(
                "app.media.hmac-secret (MEDIA_HMAC_SECRET)",
                props.getMedia().getHmacSecret(),
                seenSecretFingerprints,
                violations);

        validateCoreUtf8Secret(
                "app.enrollment.activation-code-hmac-secret (ACTIVATION_CODE_HMAC_SECRET)",
                props.getEnrollment().getActivationCodeHmacSecret(),
                seenSecretFingerprints,
                violations);

        validateCoreUtf8Secret(
                "app.enrollment.export-encryption-secret (ACTIVATION_CODE_EXPORT_ENCRYPTION_SECRET)",
                props.getEnrollment().getExportEncryptionSecret(),
                seenSecretFingerprints,
                violations);

        validateCoreUtf8Secret(
                "app.attachment.hmac-secret (ATTACHMENT_HMAC_SECRET)",
                props.getAttachment().getHmacSecret(),
                seenSecretFingerprints,
                violations);

        // 2. Refresh cookie & password hashing cryptographic posture
        AppProperties.RefreshCookieProperties cookie = props.getSecurity().getJwt().getRefreshCookie();
        if (!cookie.isSecure()) {
            violations.add("app.security.jwt.refresh-cookie.secure (REFRESH_COOKIE_SECURE) must be true in prod");
        }
        String sameSite = cookie.getSameSite();
        if (isBlank(sameSite) || (!"strict".equalsIgnoreCase(sameSite.trim()) && !"lax".equalsIgnoreCase(sameSite.trim()))) {
            violations.add("app.security.jwt.refresh-cookie.same-site must be 'Strict' or 'Lax' in prod");
        }

        int bcryptStrength = props.getSecurity().getPassword().getBcryptStrength();
        if (bcryptStrength < MIN_BCRYPT_STRENGTH || bcryptStrength > MAX_BCRYPT_STRENGTH) {
            violations.add("app.security.password.bcrypt-strength must be between "
                    + MIN_BCRYPT_STRENGTH + " and " + MAX_BCRYPT_STRENGTH + " in prod");
        }

        // 3. OTP / SMS Provider (must be real HTTP gateway, never mock)
        validateOtpAndSmsProvider(props.getOtp(), violations);

        // 4. Video Provider (must be Bunny Stream, never mock or local)
        validateVideoProvider(props.getVideo(), violations);

        // 5. Production CORS strict HTTPS origin enforcement (PROD-CFG-11)
        validateProductionCors(props.getCors(), violations);

        // 6. Dedicated Prometheus scraper token (PROD-CFG-09)
        validatePrometheusScraperToken(props.getObservability(), seenSecretFingerprints, violations);

        // 7. Optional feature-gated external services (validated ONLY when explicitly enabled/configured)
        validateOptionalExternalFeatures(props, violations);

        return violations;
    }

    private void validateBase64JwtSecret(
            String label,
            String rawValue,
            Map<String, String> seenFingerprints,
            List<String> violations) {
        if (isBlank(rawValue)) {
            violations.add(label + " must not be blank");
            return;
        }
        String trimmed = rawValue.trim();
        if (isForbiddenDefaultOrPlaceholder(trimmed)) {
            violations.add(label + " must not use a development default or placeholder value");
            return;
        }
        byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(trimmed);
        } catch (IllegalArgumentException ex) {
            violations.add(label + " must be valid Base64");
            return;
        }
        if (decoded.length < MIN_CORE_SECRET_BYTES) {
            violations.add(label + " must decode to at least " + MIN_CORE_SECRET_BYTES + " bytes (256 bits)");
            return;
        }
        if (countDistinctChars(trimmed) < MIN_CORE_DISTINCT_CHARS) {
            violations.add(label + " has insufficient character diversity (weak secret)");
            return;
        }
        registerSecretFingerprint(label, trimmed.getBytes(StandardCharsets.UTF_8), seenFingerprints, violations);
        registerSecretFingerprint(label, decoded, seenFingerprints, violations);
    }

    private void validateCoreUtf8Secret(
            String label,
            String rawValue,
            Map<String, String> seenFingerprints,
            List<String> violations) {
        if (isBlank(rawValue)) {
            violations.add(label + " must not be blank");
            return;
        }
        String trimmed = rawValue.trim();
        if (isForbiddenDefaultOrPlaceholder(trimmed)) {
            violations.add(label + " must not use a development default or placeholder value");
            return;
        }
        byte[] utf8 = trimmed.getBytes(StandardCharsets.UTF_8);
        if (utf8.length < MIN_CORE_SECRET_BYTES) {
            violations.add(label + " must be at least " + MIN_CORE_SECRET_BYTES + " bytes (256 bits)");
            return;
        }
        if (countDistinctChars(trimmed) < MIN_CORE_DISTINCT_CHARS) {
            violations.add(label + " has insufficient character diversity (weak secret)");
            return;
        }
        registerSecretFingerprint(label, utf8, seenFingerprints, violations);
    }

    private void validateOtpAndSmsProvider(AppProperties.OtpProperties otp, List<String> violations) {
        String provider = otp.getProvider();
        if (isBlank(provider) || !"http".equalsIgnoreCase(provider.trim())) {
            violations.add("app.otp.provider (OTP_PROVIDER) must be 'http' in prod (mock provider is forbidden)");
            return;
        }

        AppProperties.OtpProperties.SmsProperties sms = otp.getSms();
        validateHttpsEndpoint("app.otp.sms.endpoint-url (SMS_ENDPOINT_URL)", sms.getEndpointUrl(), violations);
        validateExternalApiKey("app.otp.sms.api-key (SMS_API_KEY)", sms.getApiKey(), violations);

        if (isBlank(sms.getSenderId()) || isForbiddenDefaultOrPlaceholder(sms.getSenderId().trim())) {
            violations.add("app.otp.sms.sender-id (SMS_SENDER_ID) must be configured with a valid sender ID");
        }
    }

    private void validateVideoProvider(AppProperties.VideoProperties video, List<String> violations) {
        String provider = video.getProvider();
        if (isBlank(provider) || !"bunny".equalsIgnoreCase(provider.trim())) {
            violations.add("app.video.provider (VIDEO_PROVIDER) must be 'bunny' in prod ('mock' and 'local' are forbidden)");
            return;
        }

        AppProperties.VideoProperties.BunnyProperties bunny = video.getBunny();
        if (isBlank(bunny.getLibraryId()) || isForbiddenDefaultOrPlaceholder(bunny.getLibraryId().trim())) {
            violations.add("app.video.bunny.library-id (BUNNY_STREAM_LIBRARY_ID) must be configured in prod");
        }
        if (isBlank(bunny.getCdnHostname())
                || isForbiddenDefaultOrPlaceholder(bunny.getCdnHostname().trim())
                || isExampleOrLoopbackHost(bunny.getCdnHostname().trim())) {
            violations.add("app.video.bunny.cdn-hostname (BUNNY_STREAM_CDN_HOST) must be a valid production hostname");
        }
        validateExternalApiKey("app.video.bunny.api-key (BUNNY_STREAM_API_KEY)", bunny.getApiKey(), violations);
        validateExternalApiKey("app.video.bunny.token-auth-key (BUNNY_STREAM_TOKEN_KEY)", bunny.getTokenAuthKey(), violations);

        if (!isBlank(bunny.getApiKey()) && !isBlank(bunny.getTokenAuthKey())
                && bunny.getApiKey().trim().equals(bunny.getTokenAuthKey().trim())) {
            violations.add("app.video.bunny.api-key (BUNNY_STREAM_API_KEY) and app.video.bunny.token-auth-key "
                    + "(BUNNY_STREAM_TOKEN_KEY) must be distinct keys");
        }

        // Optional Bunny read-only API key: not forced when blank, validated if operator sets one
        if (!isBlank(bunny.getReadOnlyApiKey())) {
            validateExternalApiKey("app.video.bunny.read-only-api-key (BUNNY_STREAM_READ_ONLY_KEY)",
                    bunny.getReadOnlyApiKey(), violations);
        }
    }

    private void validateProductionCors(AppProperties.CorsProperties cors, List<String> violations) {
        List<String> rawOrigins = cors == null ? null : cors.getAllowedOrigins();
        if (rawOrigins == null || rawOrigins.isEmpty()) {
            violations.add("app.cors.allowed-origins (CORS_ALLOWED_ORIGINS) must contain at least one explicit HTTPS production origin");
            return;
        }
        int validCount = 0;
        for (String raw : rawOrigins) {
            if (isBlank(raw)) {
                violations.add("app.cors.allowed-origins (CORS_ALLOWED_ORIGINS) must not contain blank entries");
                continue;
            }
            String trimmed = raw.trim();
            if (trimmed.contains("*")) {
                violations.add("app.cors.allowed-origins (CORS_ALLOWED_ORIGINS) must not use wildcards ('*') with credentials enabled");
                continue;
            }
            if (isForbiddenDefaultOrPlaceholder(trimmed)) {
                violations.add("app.cors.allowed-origins (CORS_ALLOWED_ORIGINS) must not contain placeholder values");
                continue;
            }
            URI uri;
            try {
                uri = URI.create(trimmed);
            } catch (IllegalArgumentException ex) {
                violations.add("app.cors.allowed-origins (CORS_ALLOWED_ORIGINS) contains an invalid URI origin");
                continue;
            }
            if (!"https".equalsIgnoreCase(uri.getScheme()) || isBlank(uri.getHost())) {
                violations.add("app.cors.allowed-origins (CORS_ALLOWED_ORIGINS) must use https:// origins only in prod");
                continue;
            }
            if (uri.getRawUserInfo() != null
                    || (uri.getRawPath() != null && !uri.getRawPath().isEmpty())
                    || uri.getRawQuery() != null
                    || uri.getRawFragment() != null) {
                violations.add("app.cors.allowed-origins (CORS_ALLOWED_ORIGINS) entries must be exact origins (scheme://host[:port]) without path, trailing slash, query, or fragment");
                continue;
            }
            if (isExampleOrLoopbackHost(uri.getHost())) {
                violations.add("app.cors.allowed-origins (CORS_ALLOWED_ORIGINS) must not allow localhost, loopback, or example origins in prod");
                continue;
            }
            validCount++;
        }
        if (validCount == 0 && violations.stream().noneMatch(v -> v.contains("CORS_ALLOWED_ORIGINS"))) {
            violations.add("app.cors.allowed-origins (CORS_ALLOWED_ORIGINS) must contain at least one valid HTTPS production origin");
        }
    }

    private void validatePrometheusScraperToken(
            AppProperties.ObservabilityProperties obs,
            Map<String, String> seenFingerprints,
            List<String> violations) {
        String label = "app.observability.prometheus-scrape-token (PROMETHEUS_SCRAPE_TOKEN / PROMETHEUS_SCRAPE_TOKEN_FILE)";
        if (obs == null) {
            violations.add(label + " must be configured in prod");
            return;
        }
        String filePath = obs.getPrometheusScrapeTokenFile();
        String effectiveToken = null;
        if (!isBlank(filePath)) {
            Path p = Path.of(filePath.trim());
            if (!Files.isRegularFile(p) || !Files.isReadable(p)) {
                violations.add(label + " file does not exist or is not readable");
                return;
            }
            try {
                effectiveToken = Files.readString(p, StandardCharsets.UTF_8).trim();
            } catch (IOException ex) {
                violations.add(label + " file could not be read");
                return;
            }
        } else {
            effectiveToken = obs.getPrometheusScrapeToken();
        }
        validateCoreUtf8Secret(label, effectiveToken, seenFingerprints, violations);
    }

    private void validateOptionalExternalFeatures(AppProperties props, List<String> violations) {
        // Cloudflare Turnstile CAPTCHA: validated strictly when enabled; not forced when explicitly disabled
        if (props.getRateLimit().isCaptchaEnabled()) {
            validateExternalApiKey("app.rate-limit.captcha-secret (TURNSTILE_SECRET)",
                    props.getRateLimit().getCaptchaSecret(), violations);
        }

        // Question Import Vision AI: optional under 'auto'/'heuristic'; required strictly if provider='vision'
        AppProperties.QuestionImportProperties qImport = props.getQuestionImport();
        String importProvider = qImport.getProvider() == null ? "auto" : qImport.getProvider().trim().toLowerCase(Locale.ROOT);
        if ("vision".equals(importProvider)) {
            validateHttpsEndpoint("app.question-import.vision-endpoint-url (QUESTION_IMPORT_VISION_ENDPOINT_URL)",
                    qImport.getVisionEndpointUrl(), violations);
            validateExternalApiKey("app.question-import.vision-api-key (QUESTION_IMPORT_VISION_API_KEY)",
                    qImport.getVisionApiKey(), violations);
        } else if (!isBlank(qImport.getVisionApiKey())
                && isForbiddenDefaultOrPlaceholder(qImport.getVisionApiKey().trim())) {
            violations.add("app.question-import.vision-api-key (QUESTION_IMPORT_VISION_API_KEY) must not contain a placeholder value");
        }
    }

    private void validateHttpsEndpoint(String label, String url, List<String> violations) {
        if (isBlank(url)) {
            violations.add(label + " must not be blank");
            return;
        }
        String trimmed = url.trim();
        if (isForbiddenDefaultOrPlaceholder(trimmed)) {
            violations.add(label + " must not use a placeholder URL");
            return;
        }
        URI uri;
        try {
            uri = URI.create(trimmed);
        } catch (IllegalArgumentException ex) {
            violations.add(label + " must be a valid URI");
            return;
        }
        if (!"https".equalsIgnoreCase(uri.getScheme()) || isBlank(uri.getHost())) {
            violations.add(label + " must use https:// with a valid host");
            return;
        }
        if (isExampleOrLoopbackHost(uri.getHost())) {
            violations.add(label + " must not point to localhost or an example domain in prod");
        }
    }

    private void validateExternalApiKey(String label, String value, List<String> violations) {
        if (isBlank(value)) {
            violations.add(label + " must not be blank");
            return;
        }
        String trimmed = value.trim();
        if (isForbiddenDefaultOrPlaceholder(trimmed)) {
            violations.add(label + " must not use a development default or placeholder value");
            return;
        }
        if (trimmed.length() < MIN_EXTERNAL_API_KEY_LENGTH) {
            violations.add(label + " must be at least " + MIN_EXTERNAL_API_KEY_LENGTH + " characters");
            return;
        }
        if (countDistinctChars(trimmed) < MIN_EXTERNAL_DISTINCT_CHARS) {
            violations.add(label + " has insufficient character diversity (weak key)");
        }
    }

    private static void registerSecretFingerprint(
            String label,
            byte[] secretBytes,
            Map<String, String> seenFingerprints,
            List<String> violations) {
        String digest = sha256Hex(secretBytes);
        String existingOwner = seenFingerprints.putIfAbsent(digest, label);
        if (existingOwner != null && !existingOwner.equals(label)) {
            violations.add("Secret reuse detected between " + existingOwner + " and " + label
                    + "; each cryptographic function must use a unique secret");
        }
    }

    private static boolean isForbiddenDefaultOrPlaceholder(String value) {
        if (FORBIDDEN_DEV_DEFAULTS.contains(value)) {
            return true;
        }
        String lower = value.toLowerCase(Locale.ROOT);
        for (String marker : FORBIDDEN_PLACEHOLDER_MARKERS) {
            if (lower.contains(marker)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isExampleOrLoopbackHost(String host) {
        String lower = host.toLowerCase(Locale.ROOT);
        return lower.equals("localhost")
                || lower.endsWith(".localhost")
                || lower.equals("127.0.0.1")
                || lower.equals("0.0.0.0")
                || lower.equals("::1")
                || lower.equals("[::1]")
                || lower.endsWith(".local")
                || lower.endsWith(".example.com")
                || lower.equals("example.com")
                || lower.endsWith(".example.eg")
                || lower.equals("example.eg")
                || lower.contains("example.");
    }

    private static int countDistinctChars(String value) {
        return (int) value.chars().distinct().count();
    }

    private static String sha256Hex(byte[] bytes) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HEX.formatHex(md.digest(bytes));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", ex);
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
