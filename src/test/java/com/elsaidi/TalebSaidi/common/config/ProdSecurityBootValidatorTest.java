package com.elsaidi.TalebSaidi.common.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.ConfigurationPropertiesAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Positive and negative verification suite for {@link ProdSecurityBootValidator} (PROD-CFG-06).
 */
class ProdSecurityBootValidatorTest {

    private static AppProperties validProdProperties() {
        AppProperties props = new AppProperties();
        props.getCors().setAllowedOrigins(List.of("https://app.talebsaidi.com"));
        String jwtRaw = "JwtProdSigningKey_9fA2!kL8#mQ4$zX7%vB1^nC5&pR0*wT3";
        props.getSecurity().getJwt().setSecret(Base64.getEncoder().encodeToString(jwtRaw.getBytes(StandardCharsets.UTF_8)));
        props.getSecurity().getJwt().getRefreshCookie().setSecure(true);
        props.getSecurity().getJwt().getRefreshCookie().setSameSite("Strict");
        props.getSecurity().getPassword().setBcryptStrength(12);
        props.getSecurity().getDevice().setFingerprintPepper("DeviceFpPepper_3kM8!pQ2#rV6$xZ9%bN4^cW1&fH7*jL5");

        props.getOtp().setProvider("http");
        props.getOtp().setHmacSecret("OtpHmacSecret_7tY2!uI9#oP4$aS6%dF8^gH1&jK3*lZ5");
        props.getOtp().getSms().setEndpointUrl("https://sms.egypt-gateway.net/v1/messages");
        props.getOtp().getSms().setApiKey("LiveSmsApiKey_8qW3eR5tY7uI9oP2aS4dF");
        props.getOtp().getSms().setSenderId("TalebSaidi");

        props.getVideo().setProvider("bunny");
        props.getVideo().setWatermarkHmacSecret("WatermarkHmac_4zX6!cV8#bN2$mK5%jH9^gF1&dS3*aQ7");
        props.getVideo().getBunny().setLibraryId("345678");
        props.getVideo().getBunny().setCdnHostname("vz-abc123def.b-cdn.net");
        props.getVideo().getBunny().setApiKey("BunnyStreamApiKey_1a2B3c4D5e6F7g8H9i0J");
        props.getVideo().getBunny().setTokenAuthKey("BunnyTokenAuthKey_9z8Y7x6W5v4U3t2S1r0Q");

        props.getMedia().setHmacSecret("MediaImageHmac_6pL9!oK2#iJ4$uH7%yG1^tF5&rD8*eS3");
        props.getEnrollment().setActivationCodeHmacSecret("ActCodeHmacSec_2wE4!rT6#yU8$iO0%pA3^sD5&fG7*hJ9");
        props.getEnrollment().setExportEncryptionSecret("ExportAes256Key_5mN7!bV9#cX1$zL3%kJ6^hG8&fD2*sA4");
        props.getAttachment().setHmacSecret("AttachDlHmacSec_9qA1!wS3#eD5$rF7%tG9^yH2&uJ4*iK6");
        props.getObservability().setPrometheusScrapeToken("PromScrapeSvcTok_8mN4!bV6#cX2$zL9%kJ1^hG5&fD3*sA7");

        // Optional external services disabled/auto by default — must NOT block prod boot
        props.getRateLimit().setCaptchaEnabled(false);
        props.getRateLimit().setCaptchaSecret("");
        props.getQuestionImport().setProvider("auto");
        props.getQuestionImport().setVisionApiKey("");
        return props;
    }

    @Test
    @DisplayName("Positive: valid production configuration passes boot validation cleanly")
    void validProdConfig_passesValidation() {
        AppProperties props = validProdProperties();
        ProdSecurityBootValidator validator = new ProdSecurityBootValidator(props);

        assertThatCode(() -> validator.validate(props)).doesNotThrowAnyException();
        assertThat(validator.collectViolations(props)).isEmpty();
    }

    @Test
    @DisplayName("Negative: all shipped dev default secrets are rejected in prod")
    void defaultDevSecrets_allRejectedInProd() {
        AppProperties props = new AppProperties();
        props.getCors().setAllowedOrigins(List.of("https://app.talebsaidi.com"));
        props.getObservability().setPrometheusScrapeToken("PromScrapeSvcTok_8mN4!bV6#cX2$zL9%kJ1^hG5&fD3*sA7");
        props.getSecurity().getJwt().setSecret(
                "dGFsZWJfc2FpZGlfZGV2X3NlY3JldF9rZXlfZm9yX2p3dF90b2tlbl9nZW5lcmF0aW9uXzIwMjY=");
        props.getOtp().setProvider("http");
        props.getOtp().getSms().setEndpointUrl("https://sms.egypt-gateway.net/v1/messages");
        props.getOtp().getSms().setApiKey("LiveSmsApiKey_8qW3eR5tY7uI9oP2aS4dF");
        props.getVideo().setProvider("bunny");
        props.getVideo().getBunny().setLibraryId("345678");
        props.getVideo().getBunny().setCdnHostname("vz-abc123def.b-cdn.net");
        props.getVideo().getBunny().setApiKey("BunnyStreamApiKey_1a2B3c4D5e6F7g8H9i0J");
        props.getVideo().getBunny().setTokenAuthKey("BunnyTokenAuthKey_9z8Y7x6W5v4U3t2S1r0Q");

        ProdSecurityBootValidator validator = new ProdSecurityBootValidator(props);
        List<String> violations = validator.collectViolations(props);

        assertThat(violations).hasSize(8);
        assertThat(violations).anyMatch(v -> v.contains("JWT_SECRET"));
        assertThat(violations).anyMatch(v -> v.contains("DEVICE_FINGERPRINT_PEPPER"));
        assertThat(violations).anyMatch(v -> v.contains("OTP_HMAC_SECRET"));
        assertThat(violations).anyMatch(v -> v.contains("VIDEO_WATERMARK_HMAC_SECRET"));
        assertThat(violations).anyMatch(v -> v.contains("MEDIA_HMAC_SECRET"));
        assertThat(violations).anyMatch(v -> v.contains("ACTIVATION_CODE_HMAC_SECRET"));
        assertThat(violations).anyMatch(v -> v.contains("ACTIVATION_CODE_EXPORT_ENCRYPTION_SECRET"));
        assertThat(violations).anyMatch(v -> v.contains("ATTACHMENT_HMAC_SECRET"));
    }

    @Test
    @DisplayName("Negative: short, low-entropy, and placeholder secrets are rejected without leaking values")
    void weakAndPlaceholderSecrets_rejectedWithZeroLeakage() {
        AppProperties props = validProdProperties();
        String shortSecret = "TooShortSecret!99";
        String lowEntropySecret = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA";
        String placeholderSecret = "<CHANGE_ME_SUPER_SECRET_VALUE_1234567890>";

        props.getMedia().setHmacSecret(shortSecret);
        props.getOtp().setHmacSecret(lowEntropySecret);
        props.getAttachment().setHmacSecret(placeholderSecret);

        ProdSecurityBootValidator validator = new ProdSecurityBootValidator(props);

        assertThatThrownBy(() -> validator.validate(props))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("MEDIA_HMAC_SECRET")
                .hasMessageContaining("OTP_HMAC_SECRET")
                .hasMessageContaining("ATTACHMENT_HMAC_SECRET")
                .hasMessageNotContaining(shortSecret)
                .hasMessageNotContaining(lowEntropySecret)
                .hasMessageNotContaining(placeholderSecret);
    }

    @Test
    @DisplayName("Negative: duplicate secret reused across distinct crypto functions is rejected without leaking values")
    void reusedSecretsAcrossFunctions_rejectedWithZeroLeakage() {
        AppProperties props = validProdProperties();
        String sharedSecret = "SharedStrongSecret_9aB8!cD7#eF6$gH5%iJ4^kL3&mN2";
        props.getMedia().setHmacSecret(sharedSecret);
        props.getAttachment().setHmacSecret(sharedSecret);
        // Also test Base64 JWT secret reusing the exact decoded bytes of another secret
        props.getSecurity().getJwt().setSecret(
                Base64.getEncoder().encodeToString(sharedSecret.getBytes(StandardCharsets.UTF_8)));

        ProdSecurityBootValidator validator = new ProdSecurityBootValidator(props);

        assertThatThrownBy(() -> validator.validate(props))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Secret reuse detected")
                .hasMessageContaining("MEDIA_HMAC_SECRET")
                .hasMessageContaining("ATTACHMENT_HMAC_SECRET")
                .hasMessageNotContaining(sharedSecret);
    }

    @Test
    @DisplayName("Negative: REFRESH_COOKIE_SECURE=false and weak bcrypt strength are rejected in prod")
    void insecureCookieAndWeakBcrypt_rejected() {
        AppProperties props = validProdProperties();
        props.getSecurity().getJwt().getRefreshCookie().setSecure(false);
        props.getSecurity().getJwt().getRefreshCookie().setSameSite("None");
        props.getSecurity().getPassword().setBcryptStrength(10);

        ProdSecurityBootValidator validator = new ProdSecurityBootValidator(props);
        List<String> violations = validator.collectViolations(props);

        assertThat(violations).anyMatch(v -> v.contains("REFRESH_COOKIE_SECURE"));
        assertThat(violations).anyMatch(v -> v.contains("same-site"));
        assertThat(violations).anyMatch(v -> v.contains("bcrypt-strength"));
    }

    @Test
    @DisplayName("Negative: mock OTP provider and local/mock video providers are rejected in prod")
    void mockAndLocalProviders_rejectedInProd() {
        AppProperties props = validProdProperties();
        props.getOtp().setProvider("mock");
        props.getVideo().setProvider("local");

        ProdSecurityBootValidator validator = new ProdSecurityBootValidator(props);
        List<String> violations = validator.collectViolations(props);

        assertThat(violations).anyMatch(v -> v.contains("OTP_PROVIDER"));
        assertThat(violations).anyMatch(v -> v.contains("VIDEO_PROVIDER"));

        props.getVideo().setProvider("mock");
        assertThat(validator.collectViolations(props)).anyMatch(v -> v.contains("VIDEO_PROVIDER"));
    }

    @Test
    @DisplayName("Negative: http SMS with example/http URL or sandbox key and Bunny with missing/duplicate keys are rejected")
    void misconfiguredLiveProviders_rejected() {
        AppProperties props = validProdProperties();
        props.getOtp().getSms().setEndpointUrl("http://api.sms-provider.example.eg/v1/messages");
        props.getOtp().getSms().setApiKey("sandbox-api-key");
        String dupBunny = "DuplicateBunnySecretKey_1234567890AbCdEf";
        props.getVideo().getBunny().setApiKey(dupBunny);
        props.getVideo().getBunny().setTokenAuthKey(dupBunny);
        props.getVideo().getBunny().setCdnHostname("<YOUR_PULLZONE>.b-cdn.net");

        ProdSecurityBootValidator validator = new ProdSecurityBootValidator(props);

        assertThatThrownBy(() -> validator.validate(props))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("SMS_ENDPOINT_URL")
                .hasMessageContaining("SMS_API_KEY")
                .hasMessageContaining("BUNNY_STREAM_CDN_HOST")
                .hasMessageContaining("must be distinct keys")
                .hasMessageNotContaining(dupBunny);
    }

    @Test
    @DisplayName("Feature-gated optional services: Turnstile and Vision AI are enforced only when enabled")
    void optionalExternalServices_enforcedOnlyWhenEnabled() {
        AppProperties props = validProdProperties();
        // Enabled Turnstile without secret -> FAIL
        props.getRateLimit().setCaptchaEnabled(true);
        props.getRateLimit().setCaptchaSecret("");
        // Explicit vision provider without key -> FAIL
        props.getQuestionImport().setProvider("vision");
        props.getQuestionImport().setVisionApiKey("");

        ProdSecurityBootValidator validator = new ProdSecurityBootValidator(props);
        List<String> violations = validator.collectViolations(props);
        assertThat(violations).anyMatch(v -> v.contains("TURNSTILE_SECRET"));
        assertThat(violations).anyMatch(v -> v.contains("QUESTION_IMPORT_VISION_API_KEY"));

        // Provide valid values -> PASS
        props.getRateLimit().setCaptchaSecret("0x4AAAAAAA_TurnstileProdSecretKey98765");
        props.getQuestionImport().setVisionApiKey("AIzaSyProdVisionApiKey_1234567890AbCd");
        assertThat(validator.collectViolations(props)).isEmpty();
    }

    @Test
    @DisplayName("Negative (PROD-CFG-11): empty, localhost, loopback, non-HTTPS, wildcard, placeholder, or path-containing CORS origins are rejected in prod")
    void productionCorsValidation_rejectsUnsafeAndLocalOrigins() {
        ProdSecurityBootValidator validator = new ProdSecurityBootValidator(validProdProperties());

        // 1. Empty CORS origins -> FAIL
        AppProperties emptyCors = validProdProperties();
        emptyCors.getCors().setAllowedOrigins(List.of());
        assertThat(validator.collectViolations(emptyCors))
                .anyMatch(v -> v.contains("CORS_ALLOWED_ORIGINS"));

        // 2. Localhost / loopback / .local / example origins -> FAIL
        for (String badLocal : List.of(
                "http://localhost:5173",
                "https://localhost:5173",
                "https://127.0.0.1",
                "https://app.local",
                "https://talebsaidi.example.eg")) {
            AppProperties p = validProdProperties();
            p.getCors().setAllowedOrigins(List.of(badLocal));
            assertThat(validator.collectViolations(p))
                    .as("Expected prod boot rejection for local/example origin '%s'", badLocal)
                    .anyMatch(v -> v.contains("CORS_ALLOWED_ORIGINS"));
        }

        // 3. Plain HTTP production origin -> FAIL
        AppProperties httpProd = validProdProperties();
        httpProd.getCors().setAllowedOrigins(List.of("http://app.talebsaidi.com"));
        assertThat(validator.collectViolations(httpProd))
                .anyMatch(v -> v.contains("https://"));

        // 4. Wildcard origin with credentials -> FAIL
        for (String wildcard : List.of("*", "https://*.talebsaidi.com")) {
            AppProperties p = validProdProperties();
            p.getCors().setAllowedOrigins(List.of(wildcard));
            assertThat(validator.collectViolations(p))
                    .anyMatch(v -> v.contains("wildcards"));
        }

        // 5. Trailing slash / path / query / placeholder -> FAIL
        for (String malformed : List.of(
                "https://app.talebsaidi.com/",
                "https://app.talebsaidi.com/api",
                "https://<YOUR_PRODUCTION_DOMAIN>")) {
            AppProperties p = validProdProperties();
            p.getCors().setAllowedOrigins(List.of(malformed));
            assertThat(validator.collectViolations(p))
                    .as("Expected prod boot rejection for malformed/placeholder origin '%s'", malformed)
                    .anyMatch(v -> v.contains("CORS_ALLOWED_ORIGINS"));
        }

        // 6. Multiple valid HTTPS production origins -> PASS
        AppProperties multiValid = validProdProperties();
        multiValid.getCors().setAllowedOrigins(List.of("https://app.talebsaidi.com", "https://admin.talebsaidi.com"));
        assertThat(validator.collectViolations(multiValid)).isEmpty();
    }

    @Test
    @DisplayName("Positive & Negative (PROD-CFG-09): Prometheus scraper token file/value validation and reuse rejection")
    void prometheusScraperTokenValidation_supportsSecretFileAndRejectsWeakOrReused() throws Exception {
        ProdSecurityBootValidator validator = new ProdSecurityBootValidator(validProdProperties());

        // 1. Missing token and file -> FAIL
        AppProperties missing = validProdProperties();
        missing.getObservability().setPrometheusScrapeToken("");
        missing.getObservability().setPrometheusScrapeTokenFile("");
        assertThat(validator.collectViolations(missing))
                .anyMatch(v -> v.contains("PROMETHEUS_SCRAPE_TOKEN"));

        // 2. Non-existent secret file -> FAIL
        AppProperties badFile = validProdProperties();
        badFile.getObservability().setPrometheusScrapeToken("");
        badFile.getObservability().setPrometheusScrapeTokenFile("/nonexistent/prometheus_scrape_token");
        assertThat(validator.collectViolations(badFile))
                .anyMatch(v -> v.contains("file does not exist"));

        // 3. Reused secret (same as MEDIA_HMAC_SECRET) -> FAIL without leaking value
        AppProperties reused = validProdProperties();
        String mediaSec = reused.getMedia().getHmacSecret();
        reused.getObservability().setPrometheusScrapeToken(mediaSec);
        assertThatThrownBy(() -> validator.validate(reused))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Secret reuse detected")
                .hasMessageContaining("PROMETHEUS_SCRAPE_TOKEN")
                .hasMessageNotContaining(mediaSec);

        // 4. Valid Docker Secret file -> PASS
        Path secretFile = Files.createTempFile("prom-scraper-valid-", ".secret");
        try {
            Files.writeString(secretFile, "PromFileSecret_1qW2!eR3#tY4$uI5%oP6^aS7&dF8*gH9\n", StandardCharsets.UTF_8);
            AppProperties fromFile = validProdProperties();
            fromFile.getObservability().setPrometheusScrapeToken("");
            fromFile.getObservability().setPrometheusScrapeTokenFile(secretFile.toAbsolutePath().toString());
            assertThat(validator.collectViolations(fromFile)).isEmpty();
        } finally {
            Files.deleteIfExists(secretFile);
        }
    }

    @Test
    @DisplayName("Spring Boot profile activation: active in 'prod', bypassed in 'local' and 'prod,migrate'")
    void springProfileActivation_behavesAsDesigned() {
        ApplicationContextRunner baseRunner = new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ConfigurationPropertiesAutoConfiguration.class))
                .withUserConfiguration(AppProperties.class, ProdSecurityBootValidator.class);

        // 1. Active in 'prod' with insecure defaults -> context startup FAILS
        baseRunner.withPropertyValues("spring.profiles.active=prod")
                .run(ctx -> {
                    assertThat(ctx).hasFailed();
                    assertThat(ctx.getStartupFailure())
                            .hasRootCauseInstanceOf(IllegalStateException.class)
                            .hasStackTraceContaining("Production security boot validation failed");
                });

        // 2. Active in 'prod' with valid secure prod settings -> context starts cleanly
        AppProperties valid = validProdProperties();
        baseRunner.withPropertyValues(
                "spring.profiles.active=prod",
                "app.cors.allowed-origins=https://app.talebsaidi.com,https://admin.talebsaidi.com",
                "app.security.jwt.secret=" + valid.getSecurity().getJwt().getSecret(),
                "app.security.jwt.refresh-cookie.secure=true",
                "app.security.device.fingerprint-pepper=" + valid.getSecurity().getDevice().getFingerprintPepper(),
                "app.otp.provider=http",
                "app.otp.hmac-secret=" + valid.getOtp().getHmacSecret(),
                "app.otp.sms.endpoint-url=" + valid.getOtp().getSms().getEndpointUrl(),
                "app.otp.sms.api-key=" + valid.getOtp().getSms().getApiKey(),
                "app.otp.sms.sender-id=TalebSaidi",
                "app.video.provider=bunny",
                "app.video.watermark-hmac-secret=" + valid.getVideo().getWatermarkHmacSecret(),
                "app.video.bunny.library-id=345678",
                "app.video.bunny.cdn-hostname=vz-abc123def.b-cdn.net",
                "app.video.bunny.api-key=" + valid.getVideo().getBunny().getApiKey(),
                "app.video.bunny.token-auth-key=" + valid.getVideo().getBunny().getTokenAuthKey(),
                "app.media.hmac-secret=" + valid.getMedia().getHmacSecret(),
                "app.enrollment.activation-code-hmac-secret=" + valid.getEnrollment().getActivationCodeHmacSecret(),
                "app.enrollment.export-encryption-secret=" + valid.getEnrollment().getExportEncryptionSecret(),
                "app.attachment.hmac-secret=" + valid.getAttachment().getHmacSecret(),
                "app.observability.prometheus-scrape-token=" + valid.getObservability().getPrometheusScrapeToken()
        ).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            assertThat(ctx).hasSingleBean(ProdSecurityBootValidator.class);
        });

        // 3. Bypassed in 'local' and 'migrate' profiles
        baseRunner.withPropertyValues("spring.profiles.active=local")
                .run(ctx -> {
                    assertThat(ctx).hasNotFailed();
                    assertThat(ctx).doesNotHaveBean(ProdSecurityBootValidator.class);
                });
        baseRunner.withPropertyValues("spring.profiles.active=prod,migrate")
                .run(ctx -> {
                    assertThat(ctx).hasNotFailed();
                    assertThat(ctx).doesNotHaveBean(ProdSecurityBootValidator.class);
                });
    }
}
