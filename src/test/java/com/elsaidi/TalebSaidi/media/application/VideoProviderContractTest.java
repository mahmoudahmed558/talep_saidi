package com.elsaidi.TalebSaidi.media.application;

import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.media.infrastructure.video.BunnyStreamVideoProvider;
import com.elsaidi.TalebSaidi.media.infrastructure.video.MockVideoProvider;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("VideoProvider SPI Swappability & Contract Tests (MED-002)")
class VideoProviderContractTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-11-21T10:00:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
    private static final String TEST_API_KEY = "contract-secret-api-key-never-leak";
    private static final String TEST_RO_KEY = "contract-secret-ro-key-never-leak";
    private static final String TEST_TOKEN_KEY = "contract-secret-token-key-never-leak";

    private HttpServer mockBunnyServer;
    private Map<String, Integer> remoteStatuses;
    private VideoProvider mockProvider;
    private VideoProvider bunnyProvider;

    @BeforeEach
    void setUp() throws IOException {
        remoteStatuses = new ConcurrentHashMap<>();
        mockBunnyServer = HttpServer.create(new InetSocketAddress(0), 0);
        int port = mockBunnyServer.getAddress().getPort();

        mockBunnyServer.createContext("/library/816383/videos", exchange -> {
            String path = exchange.getRequestURI().getPath();
            String method = exchange.getRequestMethod();

            if ("POST".equals(method) && path.equals("/library/816383/videos")) {
                String guid = UUID.randomUUID().toString();
                remoteStatuses.put(guid, 0);
                writeJson(exchange, 200, "{\"guid\":\"" + guid + "\"}");
                return;
            }

            String guid = path.substring("/library/816383/videos/".length());
            if (!remoteStatuses.containsKey(guid)) {
                writeJson(exchange, 404, "{\"message\":\"Not Found\"}");
                return;
            }

            if ("GET".equals(method)) {
                int st = remoteStatuses.get(guid);
                writeJson(exchange, 200, "{\"guid\":\"" + guid + "\",\"status\":" + st
                        + ",\"encodeProgress\":" + (st == 4 ? 100 : 0)
                        + ",\"length\":900,\"storageSize\":123456,\"availableResolutions\":\"360p,480p,720p\"}");
            } else if ("POST".equals(method)) {
                writeJson(exchange, 200, "{\"success\":true}");
            } else if ("DELETE".equals(method)) {
                remoteStatuses.remove(guid);
                writeJson(exchange, 200, "{\"success\":true}");
            } else {
                writeJson(exchange, 405, "{}");
            }
        });
        mockBunnyServer.start();

        AppProperties props = new AppProperties();
        props.getVideo().setSignedUrlMinMinutes(30);
        props.getVideo().setSignedUrlMaxMinutes(360);
        props.getVideo().setSignedUrlExpirationMinutes(180);
        props.getVideo().setDefaultAllowedCountries("EG");

        AppProperties.VideoProperties.BunnyProperties bunny = props.getVideo().getBunny();
        bunny.setApiBaseUrl("http://localhost:" + port);
        bunny.setTusUploadUrl("https://video.bunnycdn.com/tusupload");
        bunny.setCdnHostname("vz-test.b-cdn.net");
        bunny.setLibraryId("816383");
        bunny.setApiKey(TEST_API_KEY);
        bunny.setReadOnlyApiKey(TEST_RO_KEY);
        bunny.setTokenAuthKey(TEST_TOKEN_KEY);

        mockProvider = new MockVideoProvider(props, FIXED_CLOCK);
        bunnyProvider = new BunnyStreamVideoProvider(props, HttpClient.newHttpClient(), FIXED_CLOCK);
    }

    @AfterEach
    void tearDown() {
        if (mockBunnyServer != null) {
            mockBunnyServer.stop(0);
        }
    }

    @Test
    @DisplayName("MED-002: MockVideoProvider satisfies full SPI lifecycle contract")
    void mockProviderSatisfiesContract() throws Exception {
        byte[] webhookBody = "{\"event\":\"ready\"}".getBytes(StandardCharsets.UTF_8);
        String validSig = MockVideoProvider.signMockWebhook(webhookBody);
        assertFullLifecycleContract(mockProvider, "mock", webhookBody, validSig);
    }

    @Test
    @DisplayName("MED-002: BunnyStreamVideoProvider satisfies identical SPI lifecycle contract")
    void bunnyProviderSatisfiesContract() throws Exception {
        byte[] webhookBody = "{\"VideoLibraryId\":816383,\"VideoGuid\":\"abc\",\"Status\":4}".getBytes(StandardCharsets.UTF_8);
        String validSig = hmacSha256Hex(TEST_RO_KEY, webhookBody);
        assertFullLifecycleContract(bunnyProvider, "bunny", webhookBody, validSig);
    }

    private void assertFullLifecycleContract(
            VideoProvider provider,
            String expectedName,
            byte[] webhookPayload,
            String validWebhookSig
    ) {
        assertThat(provider.getProviderName()).isEqualTo(expectedName);

        // 1. Create upload decouples internal lesson/asset UUID from providerVideoId
        UUID internalLessonRef = UUID.randomUUID();
        UploadTicket ticket = provider.createUpload(CreateUploadCommand.of("درس الفيزياء - الحركة", internalLessonRef));

        assertThat(ticket.providerName()).isEqualTo(expectedName);
        assertThat(ticket.providerVideoId()).isNotBlank().isNotEqualTo(internalLessonRef.toString());
        assertThat(ticket.protocol()).isEqualTo(UploadProtocol.TUS);
        assertThat(ticket.uploadUrl()).startsWith("https://");
        assertThat(ticket.expiresAt()).isEqualTo(FIXED_NOW.plus(Duration.ofMinutes(60)));
        assertThat(ticket.uploadHeaders()).isNotEmpty();

        // Secrets must never appear in UploadTicket or its toString()
        assertThat(ticket.uploadHeaders().values()).noneMatch(v -> v.contains(TEST_API_KEY) || v.contains(TEST_TOKEN_KEY));
        assertThat(ticket.toString()).doesNotContain(TEST_API_KEY).doesNotContain(TEST_RO_KEY).doesNotContain(TEST_TOKEN_KEY);

        // 2. Status check starts at UPLOADING
        VideoStatusInfo status = provider.getStatus(ticket.providerVideoId());
        assertThat(status.providerName()).isEqualTo(expectedName);
        assertThat(status.providerVideoId()).isEqualTo(ticket.providerVideoId());
        assertThat(status.status()).isEqualTo(VideoProcessingStatus.UPLOADING);

        // 3. Playback enforces TTL clamping [30 min .. 6 hours] and hides tokens in toString()
        PlaybackInfo tooShort = provider.createPlayback(
                CreatePlaybackCommand.of(ticket.providerVideoId(), Duration.ofMinutes(5), "student-123"));
        assertThat(tooShort.expiresAt()).isEqualTo(FIXED_NOW.plus(Duration.ofMinutes(30)));
        assertThat(tooShort.hlsUrl()).contains("/playlist.m3u8");
        assertThat(tooShort.perSegmentUserIdentityEnforced()).isFalse();
        assertThat(tooShort.toString())
                .contains("[REDACTED_SIGNED_URL]")
                .doesNotContain(tooShort.hlsUrl())
                .doesNotContain(TEST_TOKEN_KEY);

        PlaybackInfo tooLong = provider.createPlayback(
                CreatePlaybackCommand.of(ticket.providerVideoId(), Duration.ofHours(24), "student-123"));
        assertThat(tooLong.expiresAt()).isEqualTo(FIXED_NOW.plus(Duration.ofHours(6)));

        // 3b. Signed URL cryptographic verification & expiration (MED-005)
        assertThat(provider.verifyPlaybackUrl(tooShort.hlsUrl(), ticket.providerVideoId(), FIXED_NOW.plus(Duration.ofMinutes(29)))).isTrue();
        assertThat(provider.verifyPlaybackUrl(tooShort.hlsUrl(), ticket.providerVideoId(), FIXED_NOW.plus(Duration.ofMinutes(30)))).isFalse();
        assertThat(provider.verifyPlaybackUrl(tooShort.hlsUrl(), "other-video-id", FIXED_NOW.plus(Duration.ofMinutes(5)))).isFalse();

        // 4. Archive returns confirmation without throwing
        VideoArchiveResult archiveResult = provider.archive(ticket.providerVideoId());
        assertThat(archiveResult.archived()).isTrue();
        assertThat(archiveResult.providerVideoId()).isEqualTo(ticket.providerVideoId());
        assertThat(archiveResult.archivedAt()).isEqualTo(FIXED_NOW);

        // 5. Webhook verification enforces constant-time signature check
        assertThat(provider.verifyWebhookSignature(webhookPayload, validWebhookSig)).isTrue();
        assertThat(provider.verifyWebhookSignature(webhookPayload, "0000deadbeef")).isFalse();
        assertThat(provider.verifyWebhookSignature(webhookPayload, "")).isFalse();
        assertThat(provider.verifyWebhookSignature(null, validWebhookSig)).isFalse();

        // 6. Delete removes asset and is idempotent on second call
        provider.delete(ticket.providerVideoId());
        provider.delete(ticket.providerVideoId());

        assertThatThrownBy(() -> provider.getStatus(ticket.providerVideoId()))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.VIDEO_ASSET_NOT_FOUND);
    }

    private static String hmacSha256Hex(String secret, byte[] payload) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return HexFormat.of().formatHex(mac.doFinal(payload));
    }

    private static void writeJson(com.sun.net.httpserver.HttpExchange exchange, int status, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }
}
