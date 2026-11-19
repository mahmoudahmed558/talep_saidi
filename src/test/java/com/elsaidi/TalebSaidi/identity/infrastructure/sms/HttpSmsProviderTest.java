package com.elsaidi.TalebSaidi.identity.infrastructure.sms;

import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.identity.application.SmsSendResult;
import com.elsaidi.TalebSaidi.identity.domain.OtpPurpose;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class HttpSmsProviderTest {

    private HttpServer server;
    private int port;
    private AppProperties appProperties;
    private HttpSmsProvider provider;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress(0), 0);
        port = server.getAddress().getPort();
        server.start();

        appProperties = new AppProperties();
        AppProperties.OtpProperties.SmsProperties smsProps = appProperties.getOtp().getSms();
        smsProps.setEndpointUrl("http://localhost:" + port + "/v1/sms");
        smsProps.setApiKey("super-secret-test-api-key");
        smsProps.setSenderId("TalebSaidi");
        smsProps.setConnectTimeoutMs(1000);
        smsProps.setReadTimeoutMs(1500);
        smsProps.setMaxRetries(2);
        smsProps.setRetryBackoffMs(50);

        provider = new HttpSmsProvider(appProperties);
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("ID-004: Dispatches SMS to sandbox HTTP gateway and parses message ID on 200 OK")
    void dispatchesSuccessfullyToHttpGateway() {
        server.createContext("/v1/sms", exchange -> {
            assertThat(exchange.getRequestHeaders().getFirst("Authorization"))
                    .isEqualTo("Bearer super-secret-test-api-key");
            assertThat(exchange.getRequestHeaders().getFirst("Content-Type"))
                    .contains("application/json");

            String responseBody = "{\"status\":\"ACCEPTED\",\"id\":\"gw-msg-998877\"}";
            byte[] bytes = responseBody.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });

        SmsSendResult result = provider.sendOtp("+201012345678", "482910", OtpPurpose.REGISTER);

        assertThat(result.success()).isTrue();
        assertThat(result.providerName()).isEqualTo("http");
        assertThat(result.providerMessageId()).isEqualTo("gw-msg-998877");
        assertThat(result.maskedPhone()).isEqualTo("+2010****5678");

        // Verify secret key and OTP code are NOT exposed in toString()
        assertThat(result.toString())
                .doesNotContain("super-secret-test-api-key")
                .doesNotContain("482910")
                .contains("+2010****5678");
    }

    @Test
    @DisplayName("ID-004: Recovers and succeeds after transient 500 error via automatic retry")
    void succeedsAfterTransientGatewayError() {
        AtomicInteger requestCount = new AtomicInteger(0);

        server.createContext("/v1/sms", exchange -> {
            int current = requestCount.incrementAndGet();
            if (current == 1) {
                // First attempt fails with 500
                byte[] bytes = "Internal Gateway Error".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(500, bytes.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(bytes);
                }
            } else {
                // Second attempt succeeds with 200
                String responseBody = "{\"status\":\"OK\",\"id\":\"gw-retry-success\"}";
                byte[] bytes = responseBody.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, bytes.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(bytes);
                }
            }
        });

        SmsSendResult result = provider.sendOtp("+201123456789", "771122", OtpPurpose.REGISTER);

        assertThat(result.success()).isTrue();
        assertThat(result.providerMessageId()).isEqualTo("gw-retry-success");
        assertThat(requestCount.get()).isEqualTo(2);
    }

    @Test
    @DisplayName("ID-004: Exhausts retries on persistent 503 error and returns failure without crashing")
    void exhaustsRetriesOnPersistentGatewayError() {
        AtomicInteger requestCount = new AtomicInteger(0);

        server.createContext("/v1/sms", exchange -> {
            requestCount.incrementAndGet();
            byte[] bytes = "Service Unavailable".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(503, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });

        SmsSendResult result = provider.sendOtp("+201234567890", "990011", OtpPurpose.RESET_PASSWORD);

        assertThat(result.success()).isFalse();
        assertThat(result.status()).isEqualTo("HTTP_503");
        assertThat(result.errorMessage()).contains("HTTP status 503");
        // Initial attempt + 2 retries = 3 attempts total
        assertThat(requestCount.get()).isEqualTo(3);
    }

    @Test
    @DisplayName("ID-004: Fails fast without retrying client 401 Unauthorized error")
    void failsFastOnClientErrorWithoutRetrying() {
        AtomicInteger requestCount = new AtomicInteger(0);

        server.createContext("/v1/sms", exchange -> {
            requestCount.incrementAndGet();
            byte[] bytes = "Unauthorized API Key".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(401, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });

        SmsSendResult result = provider.sendOtp("+201512345678", "123123", OtpPurpose.REGISTER);

        assertThat(result.success()).isFalse();
        assertThat(result.status()).isEqualTo("HTTP_401");
        // Should NOT waste retries on 401
        assertThat(requestCount.get()).isEqualTo(1);
    }

    @Test
    @DisplayName("ID-004: Handles read timeout gracefully and returns TIMEOUT status")
    void handlesReadTimeoutGracefully() {
        appProperties.getOtp().getSms().setReadTimeoutMs(300);
        appProperties.getOtp().getSms().setMaxRetries(1);
        provider = new HttpSmsProvider(appProperties);

        server.createContext("/v1/sms", exchange -> {
            try {
                // Sleep longer than readTimeoutMs (300ms)
                Thread.sleep(800);
            } catch (InterruptedException ignored) {
            }
            byte[] bytes = "{\"id\":\"delayed\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });

        SmsSendResult result = provider.sendOtp("+201012345678", "554433", OtpPurpose.REGISTER);

        assertThat(result.success()).isFalse();
        assertThat(result.status()).isEqualTo("TIMEOUT");
        assertThat(result.errorMessage()).contains("timeout exceeded");
    }
}
