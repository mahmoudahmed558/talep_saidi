package com.elsaidi.TalebSaidi.identity.infrastructure.sms;

import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.identity.application.SmsProvider;
import com.elsaidi.TalebSaidi.identity.application.SmsSendResult;
import com.elsaidi.TalebSaidi.identity.domain.OtpPurpose;
import com.elsaidi.TalebSaidi.identity.domain.PhoneNormalizer;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/**
 * Production-ready HTTP/REST adapter for commercial SMS Gateways (ID-004, D-004).
 * <p>
 * Supported features:
 * <ul>
 *     <li>Configurable connect and read timeouts to prevent thread starvation.</li>
 *     <li>Automatic retry with exponential backoff on transient network faults and 5xx gateway errors.</li>
 *     <li>Zero secret leakage: API keys and plaintext OTP codes are never logged or exposed in error messages.</li>
 *     <li>Phone numbers are masked in all log outputs.</li>
 * </ul>
 */
@Slf4j
@Component("httpSmsProvider")
public class HttpSmsProvider implements SmsProvider {

    public static final String PROVIDER_NAME = "http";

    private final AppProperties appProperties;
    private final HttpClient httpClient;

    @Autowired
    public HttpSmsProvider(AppProperties appProperties) {
        this(appProperties, createDefaultHttpClient(appProperties));
    }

    public HttpSmsProvider(AppProperties appProperties, HttpClient httpClient) {
        this.appProperties = Objects.requireNonNull(appProperties, "appProperties must not be null");
        this.httpClient = Objects.requireNonNull(httpClient, "httpClient must not be null");
    }

    private static HttpClient createDefaultHttpClient(AppProperties appProperties) {
        int connectTimeout = appProperties.getOtp().getSms().getConnectTimeoutMs() > 0
                ? appProperties.getOtp().getSms().getConnectTimeoutMs()
                : 3000;
        return HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(connectTimeout))
                .build();
    }

    @Override
    public String getProviderName() {
        return PROVIDER_NAME;
    }

    @Override
    public SmsSendResult sendOtp(String normalizedPhone, String plainCode, OtpPurpose purpose) {
        String cleanPhone = PhoneNormalizer.normalize(normalizedPhone);
        String masked = PhoneNormalizer.maskSafe(cleanPhone);

        AppProperties.OtpProperties.SmsProperties smsProps = appProperties.getOtp().getSms();
        String endpointUrl = smsProps.getEndpointUrl();
        String apiKey = smsProps.getApiKey();
        String senderId = smsProps.getSenderId();
        int maxRetries = Math.max(0, smsProps.getMaxRetries());
        int readTimeout = smsProps.getReadTimeoutMs() > 0 ? smsProps.getReadTimeoutMs() : 5000;
        int backoffMs = Math.max(50, smsProps.getRetryBackoffMs());

        String messageText = buildMessageText(plainCode, purpose);
        String jsonPayload = String.format(
                Locale.ROOT,
                "{\"recipient\":\"%s\",\"message\":\"%s\",\"sender\":\"%s\",\"purpose\":\"%s\"}",
                cleanPhone,
                escapeJson(messageText),
                escapeJson(senderId),
                purpose.name()
        );

        int totalAttempts = maxRetries + 1;
        String lastError = null;
        String lastStatus = "UNKNOWN";

        for (int attempt = 1; attempt <= totalAttempts; attempt++) {
            try {
                HttpRequest request = HttpRequest.newBuilder()
                        .uri(URI.create(endpointUrl))
                        .timeout(Duration.ofMillis(readTimeout))
                        .header("Content-Type", "application/json; charset=UTF-8")
                        .header("Authorization", "Bearer " + apiKey)
                        .header("User-Agent", "TalebSaidi-LMS/1.0")
                        .POST(HttpRequest.BodyPublishers.ofString(jsonPayload, StandardCharsets.UTF_8))
                        .build();

                HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                int statusCode = response.statusCode();

                if (statusCode >= 200 && statusCode < 300) {
                    String msgId = extractOrGenerateMessageId(response.body());
                    log.info("[SMS_HTTP] OTP dispatched successfully: provider=http msgId={} phone={} status=DELIVERED attempt={}/{}",
                            msgId, masked, attempt, totalAttempts);
                    return SmsSendResult.success(PROVIDER_NAME, msgId, cleanPhone);
                }

                lastStatus = "HTTP_" + statusCode;
                lastError = "Gateway returned HTTP status " + statusCode;
                log.warn("[SMS_HTTP] Gateway responded with non-2xx status: code={} phone={} attempt={}/{}",
                        statusCode, masked, attempt, totalAttempts);

                // Do not retry 4xx client errors (e.g. 400 Bad Request, 401 Unauthorized, 403 Forbidden)
                if (statusCode >= 400 && statusCode < 500) {
                    break;
                }

            } catch (HttpTimeoutException ex) {
                lastStatus = "TIMEOUT";
                lastError = "Connection or read timeout exceeded (" + readTimeout + "ms)";
                log.warn("[SMS_HTTP] Timeout contacting gateway: phone={} attempt={}/{}", masked, attempt, totalAttempts);
            } catch (IOException ex) {
                lastStatus = "NETWORK_ERROR";
                lastError = "Network I/O error: " + ex.getClass().getSimpleName();
                log.warn("[SMS_HTTP] Network error contacting gateway: phone={} attempt={}/{}", masked, attempt, totalAttempts);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                lastStatus = "INTERRUPTED";
                lastError = "Thread interrupted during SMS dispatch";
                break;
            }

            if (attempt < totalAttempts) {
                try {
                    Thread.sleep((long) backoffMs * attempt);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }

        log.error("[SMS_HTTP] All SMS dispatch attempts exhausted: provider=http phone={} status={} error={}",
                masked, lastStatus, lastError);
        return SmsSendResult.failure(PROVIDER_NAME, cleanPhone, lastStatus, lastError);
    }

    private String buildMessageText(String plainCode, OtpPurpose purpose) {
        if (purpose == OtpPurpose.RESET_PASSWORD) {
            return "كود استعادة كلمة المرور لمنصة طالب صعيدي هو: " + plainCode + " (صالح لمدة 5 دقائق)";
        }
        return "كود تأكيد حسابك في منصة طالب صعيدي هو: " + plainCode + " (صالح لمدة 5 دقائق)";
    }

    private String extractOrGenerateMessageId(String body) {
        if (body != null && body.contains("\"id\":")) {
            int start = body.indexOf("\"id\":") + 5;
            int end = body.indexOf(",", start);
            if (end == -1) end = body.indexOf("}", start);
            if (end > start) {
                return body.substring(start, end).replace("\"", "").trim();
            }
        }
        return "http-" + UUID.randomUUID();
    }

    private String escapeJson(String s) {
        if (s == null) return "";
        return s.replace("\"", "\\\"").replace("\n", " ").replace("\r", "");
    }
}
