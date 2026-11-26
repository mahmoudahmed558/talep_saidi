package com.elsaidi.TalebSaidi.common.observability;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

/**
 * Exception grouping, Micrometer error telemetry, and optional Sentry/Alert webhook bridge (OPS-008).
 * Groups repeated exceptions deterministically by {@code (exceptionClass, errorCode, normalizedPath)}
 * without capturing request bodies, cookies, tokens, or student PII.
 */
@Slf4j
@Component
public class ObservabilityErrorTracker {

    private static final Pattern UUID_SEGMENT = Pattern.compile(
            "(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    private static final Pattern NUMERIC_SEGMENT = Pattern.compile("(?<=/)\\d+(?=/|$)");

    private final MeterRegistry meterRegistry;
    private final String alertWebhookUrl;
    private final HttpClient httpClient;
    private final Map<String, AtomicLong> groupedCounts = new ConcurrentHashMap<>();

    public ObservabilityErrorTracker(
            @Autowired(required = false) MeterRegistry meterRegistry,
            @Value("${ALERT_WEBHOOK_URL:}") String alertWebhookUrl) {
        this.meterRegistry = meterRegistry;
        this.alertWebhookUrl = alertWebhookUrl != null ? alertWebhookUrl.trim() : "";
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(2))
                .build();
    }

    public String recordUnhandledException(Throwable ex, String rawPath, String correlationId) {
        String normalizedPath = normalizePath(rawPath);
        String exceptionClass = ex != null ? ex.getClass().getSimpleName() : "UnknownException";
        String fingerprint = computeFingerprint(exceptionClass, "SYS-001", normalizedPath);
        long count = groupedCounts.computeIfAbsent(fingerprint, k -> new AtomicLong()).incrementAndGet();

        if (meterRegistry != null) {
            Counter.builder("taleb.errors.unhandled")
                    .description("Count of unhandled 500 server exceptions grouped by fingerprint")
                    .tag("exception", exceptionClass)
                    .tag("route", normalizedPath)
                    .tag("fingerprint", fingerprint)
                    .register(meterRegistry)
                    .increment();
        }

        if (!alertWebhookUrl.isBlank() && (count == 1 || count % 10 == 0)) {
            dispatchAlertAsync(fingerprint, exceptionClass, normalizedPath, correlationId, count);
        }
        return fingerprint;
    }

    public void recordBusinessError(String errorCode, int httpStatus, String rawPath) {
        if (meterRegistry == null) {
            return;
        }
        Counter.builder("taleb.errors.business")
                .description("Count of handled domain/business errors by error code and HTTP status")
                .tag("code", errorCode != null ? errorCode : "UNKNOWN")
                .tag("status", String.valueOf(httpStatus))
                .tag("route", normalizePath(rawPath))
                .register(meterRegistry)
                .increment();
    }

    public long getGroupedExceptionCount(String fingerprint) {
        AtomicLong counter = groupedCounts.get(fingerprint);
        return counter != null ? counter.get() : 0L;
    }

    public static String normalizePath(String rawPath) {
        if (rawPath == null || rawPath.isBlank()) {
            return "/unknown";
        }
        String clean = rawPath.split("\\?", 2)[0];
        clean = UUID_SEGMENT.matcher(clean).replaceAll("{uuid}");
        clean = NUMERIC_SEGMENT.matcher(clean).replaceAll("{id}");
        return clean;
    }

    public static String computeFingerprint(String exceptionClass, String errorCode, String normalizedPath) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest((exceptionClass + "|" + errorCode + "|" + normalizedPath)
                    .getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 8);
        } catch (Exception e) {
            return exceptionClass + ":" + errorCode;
        }
    }

    private void dispatchAlertAsync(
            String fingerprint, String exceptionClass, String route, String correlationId, long occurrences) {
        try {
            String payload = "{\"service\":\"taleb-saidi-lms\",\"severity\":\"Sev-2\",\"fingerprint\":\""
                    + fingerprint + "\",\"exception\":\"" + exceptionClass + "\",\"route\":\""
                    + MaskedJsonLogLayout.escapeJson(route) + "\",\"correlationId\":\""
                    + MaskedJsonLogLayout.escapeJson(correlationId != null ? correlationId : "none")
                    + "\",\"occurrences\":" + occurrences + ",\"timestamp\":\"" + Instant.now() + "\"}";
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(alertWebhookUrl))
                    .timeout(Duration.ofSeconds(3))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8))
                    .build();
            httpClient.sendAsync(req, HttpResponse.BodyHandlers.discarding());
        } catch (Exception ex) {
            log.warn("Non-fatal alert webhook dispatch failure for fingerprint {}: {}", fingerprint, ex.getMessage());
        }
    }
}
