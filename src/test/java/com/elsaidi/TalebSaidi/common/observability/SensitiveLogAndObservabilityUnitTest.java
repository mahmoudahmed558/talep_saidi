package com.elsaidi.TalebSaidi.common.observability;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.LoggingEvent;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit & webhook verification for OPS-007 (Structured JSON Logs, Correlation ID, PII/Secret Masking)
 * and OPS-008 (Exception Fingerprinting & Real Operational Webhook Alert Delivery).
 */
@DisplayName("OPS-007 & OPS-008: Structured JSON Log Masking, Exception Grouping & Alert Webhook Delivery")
class SensitiveLogAndObservabilityUnitTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    @DisplayName("OPS-007: SensitiveLogMasker masks Egyptian phones, passwords, OTPs, Bearer JWTs, and activation codes")
    void sensitiveLogMasker_redactsAllSecretsAndMasksPhones() {
        String raw = "Login failed for phone=01012345678 (+201198765432) payload={\"password\":\"SuperSecret!123\",\"otp\":\"849201\"} "
                + "auth=Bearer eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.secretPayload code=ABCD-EFGH-JKLM-NPQR";

        String masked = SensitiveLogMasker.mask(raw);

        assertThat(masked).contains("010****5678");
        assertThat(masked).contains("011****5432");
        assertThat(masked).doesNotContain("01012345678");
        assertThat(masked).doesNotContain("201198765432");
        assertThat(masked).doesNotContain("SuperSecret!123");
        assertThat(masked).doesNotContain("849201");
        assertThat(masked).doesNotContain("eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9");
        assertThat(masked).doesNotContain("ABCD-EFGH-JKLM-NPQR");
        assertThat(masked).contains("\"password\":\"[REDACTED]\"");
        assertThat(masked).contains("\"otp\":\"[REDACTED]\"");
        assertThat(masked).contains("Bearer [REDACTED]");
        assertThat(masked).contains("****-****-****-****");
    }

    @Test
    @DisplayName("OPS-007: MaskedJsonLogLayout emits valid single-line NDJSON with correlationId and masked message")
    void maskedJsonLogLayout_emitsSearchableCorrelationJsonWithoutSecrets() throws Exception {
        LoggerContext ctx = (LoggerContext) LoggerFactory.getILoggerFactory();
        Logger logger = ctx.getLogger("com.elsaidi.TalebSaidi.AuthAudit");

        LoggingEvent event = new LoggingEvent(
                Logger.class.getName(),
                logger,
                Level.WARN,
                "OTP requested by 01234567890 with refreshToken=raw_refresh_secret_value",
                new IllegalStateException("Token failure for Bearer secret_jwt_token_value_12345"),
                null);
        event.setTimeStamp(System.currentTimeMillis());
        event.setMDCPropertyMap(Map.of(
                "correlationId", "corr-saidi-998877",
                "httpMethod", "POST",
                "httpPath", "/api/v1/auth/resend-otp"));

        MaskedJsonLogLayout layout = new MaskedJsonLogLayout();
        layout.setServiceName("TalebSaidi");
        layout.start();

        String line = layout.doLayout(event);
        assertThat(line).endsWith("\n");
        assertThat(line.trim()).doesNotContain("\n");

        JsonNode json = objectMapper.readTree(line);
        assertThat(json.get("service").asText()).isEqualTo("TalebSaidi");
        assertThat(json.get("level").asText()).isEqualTo("WARN");
        assertThat(json.get("correlationId").asText()).isEqualTo("corr-saidi-998877");
        assertThat(json.get("httpMethod").asText()).isEqualTo("POST");
        assertThat(json.get("httpPath").asText()).isEqualTo("/api/v1/auth/resend-otp");
        assertThat(json.get("message").asText()).contains("012****7890");
        assertThat(json.get("message").asText()).contains("refreshToken=[REDACTED]");
        assertThat(json.get("message").asText()).doesNotContain("raw_refresh_secret_value");
        assertThat(json.get("stackTrace").asText()).contains("Bearer [REDACTED]");
        assertThat(json.get("stackTrace").asText()).doesNotContain("secret_jwt_token_value_12345");
    }

    @Test
    @DisplayName("PROD-CFG-12: MaskedJsonLogLayout redacts raw 3-segment JWT, OTP, password, and Egyptian phones on stdout NDJSON")
    void maskedJsonLogLayout_redactsRawJwtOtpPasswordAndAllEgyptianPhoneFormats() throws Exception {
        LoggerContext ctx = (LoggerContext) LoggerFactory.getILoggerFactory();
        Logger logger = ctx.getLogger("com.elsaidi.TalebSaidi.ProdLoggingAudit");

        String rawJwt = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIiOiIxMjM0NTY3ODkwIiwicm9sZSI6IlNUVURFTlQifQ.SflKxwRJSMeKKF2QT4fwpMeJf36POk6yJV_adQssw5-";
        String msg = "Auth event rawJwt=" + rawJwt
                + " otp=918273 json={\"otp\":445566,\"password\":\"MyProdPass#99\",\"apiKey\":\"live-key-778899\"} "
                + "phones=01099887766, +201555443322, 00201112223344";

        LoggingEvent event = new LoggingEvent(
                Logger.class.getName(),
                logger,
                Level.INFO,
                msg,
                null,
                null);
        event.setTimeStamp(System.currentTimeMillis());
        event.setMDCPropertyMap(Map.of("correlationId", "corr-wave-c3-001"));

        MaskedJsonLogLayout layout = new MaskedJsonLogLayout();
        layout.setServiceName("TalebSaidi");
        layout.start();

        String line = layout.doLayout(event);
        assertThat(line).endsWith("\n");
        assertThat(line.trim()).doesNotContain("\n");

        JsonNode json = objectMapper.readTree(line);
        String sanitized = json.get("message").asText();
        assertThat(sanitized).contains("[JWT_REDACTED]");
        assertThat(sanitized).doesNotContain(rawJwt);
        assertThat(sanitized).doesNotContain("eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9");
        assertThat(sanitized).doesNotContain("918273");
        assertThat(sanitized).doesNotContain("445566");
        assertThat(sanitized).doesNotContain("MyProdPass#99");
        assertThat(sanitized).doesNotContain("live-key-778899");
        assertThat(sanitized).doesNotContain("01099887766");
        assertThat(sanitized).doesNotContain("201555443322");
        assertThat(sanitized).doesNotContain("00201112223344");
        assertThat(sanitized).contains("010****7766");
        assertThat(sanitized).contains("015****3322");
        assertThat(sanitized).contains("011****3344");
    }

    @Test
    @DisplayName("PROD-CFG-12: logback-spring.xml writes stdout-only NDJSON in staging,prod,migrate with zero file appenders")
    void logbackSpringXml_usesStdoutOnlyNdjsonWithoutSharedFileAppender() throws Exception {
        try (InputStream is = getClass().getClassLoader().getResourceAsStream("logback-spring.xml")) {
            assertThat(is).as("logback-spring.xml must exist on classpath").isNotNull();
            String xml = new String(is.readAllBytes(), StandardCharsets.UTF_8);
            assertThat(xml).contains("name=\"staging,prod,migrate\"");
            assertThat(xml).contains("CONSOLE_JSON");
            assertThat(xml).contains("MaskedJsonLogLayout");
            assertThat(xml).doesNotContain("RollingFileAppender");
            assertThat(xml).doesNotContain("ROLLING_JSON_FILE");
            assertThat(xml).doesNotContain("converterClass=");
        }
    }

    @Test
    @DisplayName("OPS-008: ObservabilityErrorTracker groups UUID routes into one fingerprint and delivers real webhook alert")
    void observabilityErrorTracker_groupsExceptionsAndDeliversWebhookAlert() throws Exception {
        BlockingQueue<String> receivedPayloads = new LinkedBlockingQueue<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/alerts/test", exchange -> {
            try (InputStream is = exchange.getRequestBody()) {
                receivedPayloads.offer(new String(is.readAllBytes(), StandardCharsets.UTF_8));
            }
            exchange.sendResponseHeaders(200, 2);
            exchange.getResponseBody().write("OK".getBytes(StandardCharsets.UTF_8));
            exchange.close();
        });
        server.start();

        try {
            String webhookUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/alerts/test";
            SimpleMeterRegistry registry = new SimpleMeterRegistry();
            ObservabilityErrorTracker tracker = new ObservabilityErrorTracker(registry, webhookUrl);

            String fp1 = tracker.recordUnhandledException(
                    new IllegalStateException("Simulated Failure"),
                    "/api/v1/student/courses/" + UUID.randomUUID() + "/lessons/" + UUID.randomUUID(),
                    "cid-alert-001");
            String fp2 = tracker.recordUnhandledException(
                    new IllegalStateException("Simulated Failure 2"),
                    "/api/v1/student/courses/" + UUID.randomUUID() + "/lessons/" + UUID.randomUUID(),
                    "cid-alert-002");

            assertThat(fp1).isEqualTo(fp2);
            assertThat(tracker.getGroupedExceptionCount(fp1)).isEqualTo(2L);
            assertThat(registry.find("taleb.errors.unhandled").counter()).isNotNull();
            assertThat(registry.find("taleb.errors.unhandled").counter().count()).isEqualTo(2.0);

            String alertJson = receivedPayloads.poll(5, TimeUnit.SECONDS);
            assertThat(alertJson).as("Alert webhook must receive JSON payload on first unhandled exception").isNotNull();
            JsonNode alert = objectMapper.readTree(alertJson);
            assertThat(alert.get("fingerprint").asText()).isEqualTo(fp1);
            assertThat(alert.get("correlationId").asText()).isEqualTo("cid-alert-001");
            assertThat(alert.get("route").asText()).isEqualTo("/api/v1/student/courses/{uuid}/lessons/{uuid}");
        } finally {
            server.stop(0);
        }
    }
}
