package com.elsaidi.TalebSaidi.media.infrastructure.video;

import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.media.application.CreatePlaybackCommand;
import com.elsaidi.TalebSaidi.media.application.CreateUploadCommand;
import com.elsaidi.TalebSaidi.media.application.PlaybackInfo;
import com.elsaidi.TalebSaidi.media.application.UploadProtocol;
import com.elsaidi.TalebSaidi.media.application.UploadTicket;
import com.elsaidi.TalebSaidi.media.application.VideoArchiveResult;
import com.elsaidi.TalebSaidi.media.application.VideoProcessingStatus;
import com.elsaidi.TalebSaidi.media.application.VideoStatusInfo;
import com.sun.net.httpserver.HttpExchange;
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
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HexFormat;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("BunnyStreamVideoProvider HTTP Mock & Cryptography Tests (MED-002)")
class BunnyStreamVideoProviderHttpMockTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-11-21T12:00:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);

    private static final String LIB_ID = "816383";
    private static final String API_KEY = "unit-test-rw-api-key-super-secret";
    private static final String RO_KEY = "unit-test-ro-api-key-super-secret";
    private static final String TOKEN_KEY = "unit-test-token-key-super-secret";
    private static final String CDN_HOST = "vz-547a021b-c27.b-cdn.net";

    private HttpServer server;
    private AppProperties props;
    private BunnyStreamVideoProvider provider;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress(0), 0);
        int port = server.getAddress().getPort();
        server.start();

        props = new AppProperties();
        props.getVideo().setProvider("bunny");
        props.getVideo().setSignedUrlMinMinutes(30);
        props.getVideo().setSignedUrlMaxMinutes(360);
        props.getVideo().setSignedUrlExpirationMinutes(180);
        props.getVideo().setUploadTicketExpirationMinutes(60);
        props.getVideo().setDefaultAllowedCountries("EG");

        AppProperties.VideoProperties.BunnyProperties bunny = props.getVideo().getBunny();
        bunny.setApiBaseUrl("http://localhost:" + port);
        bunny.setTusUploadUrl("https://video.bunnycdn.com/tusupload");
        bunny.setCdnHostname(CDN_HOST);
        bunny.setLibraryId(LIB_ID);
        bunny.setApiKey(API_KEY);
        bunny.setReadOnlyApiKey(RO_KEY);
        bunny.setTokenAuthKey(TOKEN_KEY);
        bunny.setArchiveCollectionId("col-archive-2026");
        bunny.setConnectTimeoutMs(1000);
        bunny.setReadTimeoutMs(1000);
        bunny.setMaxRetries(2);
        bunny.setRetryBackoffMs(50);

        provider = new BunnyStreamVideoProvider(props, HttpClient.newHttpClient(), FIXED_CLOCK);
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("MED-002: createUpload calls Bunny API with AccessKey and emits safe TUS SHA-256 signature without leaking API key")
    void createUploadGeneratesValidTusSignatureWithoutLeakingApiKey() throws Exception {
        AtomicReference<String> capturedAuthHeader = new AtomicReference<>();
        AtomicReference<String> capturedBody = new AtomicReference<>();
        String expectedGuid = "dac1131b-7b91-4628-8e45-4e1af7b5ed47";

        server.createContext("/library/" + LIB_ID + "/videos", exchange -> {
            capturedAuthHeader.set(exchange.getRequestHeaders().getFirst("AccessKey"));
            capturedBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            writeResponse(exchange, 200, "{\"guid\":\"" + expectedGuid + "\",\"title\":\"شرح النحو\"}");
        });

        UploadTicket ticket = provider.createUpload(CreateUploadCommand.ofTitle("شرح النحو - الوحدة الأولى"));

        assertThat(capturedAuthHeader.get()).isEqualTo(API_KEY);
        assertThat(capturedBody.get()).contains("شرح النحو - الوحدة الأولى");

        long expectedExp = FIXED_NOW.plus(Duration.ofMinutes(60)).getEpochSecond();
        String expectedSig = sha256Hex(LIB_ID + API_KEY + expectedExp + expectedGuid);

        assertThat(ticket.providerName()).isEqualTo("bunny");
        assertThat(ticket.providerVideoId()).isEqualTo(expectedGuid);
        assertThat(ticket.protocol()).isEqualTo(UploadProtocol.TUS);
        assertThat(ticket.uploadUrl()).isEqualTo("https://video.bunnycdn.com/tusupload");
        assertThat(ticket.uploadHeaders())
                .containsEntry("AuthorizationSignature", expectedSig)
                .containsEntry("AuthorizationExpire", String.valueOf(expectedExp))
                .containsEntry("LibraryId", LIB_ID)
                .containsEntry("VideoId", expectedGuid);

        // Must never expose master keys in headers or toString
        assertThat(ticket.uploadHeaders().values()).noneMatch(v -> v.contains(API_KEY) || v.contains(RO_KEY));
        assertThat(ticket.toString()).doesNotContain(API_KEY).doesNotContain(expectedSig);
    }

    @Test
    @DisplayName("MED-002: getStatus uses Read-Only key and accurately maps Bunny statuses (0..6) and metadata")
    void getStatusMapsAllLiveVerifiedBunnyStatesAccurately() {
        String guid = "video-ready-001";
        AtomicReference<String> capturedKey = new AtomicReference<>();

        server.createContext("/library/" + LIB_ID + "/videos/" + guid, exchange -> {
            capturedKey.set(exchange.getRequestHeaders().getFirst("AccessKey"));
            writeResponse(exchange, 200, """
                    {
                      "guid": "video-ready-001",
                      "status": 4,
                      "encodeProgress": 100,
                      "length": 1140,
                      "storageSize": 34058382,
                      "availableResolutions": "240p, 360p, 480p, 720p"
                    }
                    """);
        });

        VideoStatusInfo ready = provider.getStatus(guid);
        assertThat(capturedKey.get()).isEqualTo(RO_KEY);
        assertThat(ready.status()).isEqualTo(VideoProcessingStatus.READY);
        assertThat(ready.encodeProgressPercent()).isEqualTo(100);
        assertThat(ready.durationSec()).isEqualTo(1140);
        assertThat(ready.storageSizeBytes()).isEqualTo(34058382L);
        assertThat(ready.availableResolutions()).containsExactly("240p", "360p", "480p", "720p");
        assertThat(ready.failureReason()).isNull();

        // Direct unit verification of all live-observed Bunny numeric statuses
        assertThat(BunnyStreamVideoProvider.mapBunnyStatus(0, 0)).isEqualTo(VideoProcessingStatus.UPLOADING);
        assertThat(BunnyStreamVideoProvider.mapBunnyStatus(1, 0)).isEqualTo(VideoProcessingStatus.UPLOADING);
        assertThat(BunnyStreamVideoProvider.mapBunnyStatus(2, 5)).isEqualTo(VideoProcessingStatus.PROCESSING);
        assertThat(BunnyStreamVideoProvider.mapBunnyStatus(3, 40)).isEqualTo(VideoProcessingStatus.PROCESSING);
        assertThat(BunnyStreamVideoProvider.mapBunnyStatus(4, 80)).isEqualTo(VideoProcessingStatus.PROCESSING);
        assertThat(BunnyStreamVideoProvider.mapBunnyStatus(4, 100)).isEqualTo(VideoProcessingStatus.READY);
        assertThat(BunnyStreamVideoProvider.mapBunnyStatus(5, 5)).isEqualTo(VideoProcessingStatus.FAILED);
        assertThat(BunnyStreamVideoProvider.mapBunnyStatus(6, 0)).isEqualTo(VideoProcessingStatus.FAILED);
    }

    @Test
    @DisplayName("MED-002: getStatus extracts sanitized failureReason for Bunny FAILED status=5")
    void getStatusExtractsFailureReasonOnFailedVideo() {
        String guid = "video-corrupt-555";
        server.createContext("/library/" + LIB_ID + "/videos/" + guid, exchange ->
                writeResponse(exchange, 200, """
                        {
                          "guid": "video-corrupt-555",
                          "status": 5,
                          "encodeProgress": 5,
                          "length": 0,
                          "storageSize": 0,
                          "transcodingMessages": [
                            {"level": 1, "message": "Variable framerate warning"},
                            {"level": 3, "message": "Invalid file. Cannot load source video stream"}
                          ]
                        }
                        """));

        VideoStatusInfo failed = provider.getStatus(guid);
        assertThat(failed.status()).isEqualTo(VideoProcessingStatus.FAILED);
        assertThat(failed.failureReason()).isEqualTo("Invalid file. Cannot load source video stream");
    }

    @Test
    @DisplayName("MED-002: createPlayback mints exact Bunny Path Token V2 covering manifest and segments with Geo EG")
    void createPlaybackMintsExactBunnyPathTokenV2() throws Exception {
        String guid = "dac1131b-7b91-4628-8e45-4e1af7b5ed47";
        PlaybackInfo info = provider.createPlayback(
                new CreatePlaybackCommand(guid, Duration.ofMinutes(90), "student-uuid-99", "eg"));

        long expectedExp = FIXED_NOW.plus(Duration.ofMinutes(90)).getEpochSecond();
        String tokenPath = "/" + guid + "/";
        // Alphabetical param sorting: token_countries=EG&token_path=/guid/
        String rawParams = "token_countries=EG&token_path=" + tokenPath;
        byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest((TOKEN_KEY + tokenPath + expectedExp + rawParams).getBytes(StandardCharsets.UTF_8));
        String expectedToken = Base64.getUrlEncoder().withoutPadding().encodeToString(digest);

        String expectedUrl = "https://" + CDN_HOST
                + "/bcdn_token=" + expectedToken
                + "&expires=" + expectedExp
                + "&token_countries=EG&token_path=%2F" + guid + "%2F"
                + "/" + guid + "/playlist.m3u8";

        assertThat(info.providerName()).isEqualTo("bunny");
        assertThat(info.hlsUrl()).isEqualTo(expectedUrl);
        assertThat(info.expiresAt()).isEqualTo(FIXED_NOW.plus(Duration.ofMinutes(90)));
        assertThat(info.perSegmentUserIdentityEnforced()).isFalse();
        assertThat(info.toString())
                .doesNotContain(expectedToken)
                .doesNotContain(TOKEN_KEY)
                .contains("[REDACTED_SIGNED_URL]");
    }

    @Test
    @DisplayName("MED-002: archive updates Bunny video with archived metaTag and configured archive collectionId")
    void archiveSendsCollectionAndArchivedTag() {
        String guid = "video-archive-01";
        AtomicReference<String> capturedBody = new AtomicReference<>();
        AtomicReference<String> capturedMethod = new AtomicReference<>();

        server.createContext("/library/" + LIB_ID + "/videos/" + guid, exchange -> {
            capturedMethod.set(exchange.getRequestMethod());
            capturedBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            writeResponse(exchange, 200, "{\"success\":true}");
        });

        VideoArchiveResult result = provider.archive(guid);
        assertThat(capturedMethod.get()).isEqualTo("POST");
        assertThat(capturedBody.get()).contains("col-archive-2026").contains("archived").contains("true");
        assertThat(result.archived()).isTrue();
        assertThat(result.providerVideoId()).isEqualTo(guid);
    }

    @Test
    @DisplayName("MED-002: transient 500 error retries automatically and succeeds on retry")
    void retriesOnTransient500AndSucceeds() {
        String guid = "video-retry-01";
        AtomicInteger calls = new AtomicInteger();

        server.createContext("/library/" + LIB_ID + "/videos/" + guid, exchange -> {
            if (calls.incrementAndGet() == 1) {
                writeResponse(exchange, 500, "Upstream Bunny transient error");
            } else {
                writeResponse(exchange, 200, "{\"guid\":\"" + guid + "\",\"status\":4,\"encodeProgress\":100,\"length\":65}");
            }
        });

        VideoStatusInfo info = provider.getStatus(guid);
        assertThat(calls.get()).isEqualTo(2);
        assertThat(info.status()).isEqualTo(VideoProcessingStatus.READY);
    }

    @Test
    @DisplayName("MED-002: 401/403 does not retry, maps to VIDEO_PROVIDER_MISCONFIGURED, and leaks zero secrets")
    void authFailureMapsToMisconfiguredWithoutLeakingSecrets() {
        String guid = "video-auth-err";
        AtomicInteger calls = new AtomicInteger();

        server.createContext("/library/" + LIB_ID + "/videos/" + guid, exchange -> {
            calls.incrementAndGet();
            writeResponse(exchange, 401, "Unauthorized key=" + RO_KEY);
        });

        assertThatThrownBy(() -> provider.getStatus(guid))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> {
                    BusinessException be = (BusinessException) ex;
                    assertThat(be.getErrorCode()).isEqualTo(ErrorCode.VIDEO_PROVIDER_MISCONFIGURED);
                    assertThat(be.getMessage()).doesNotContain(RO_KEY).doesNotContain(API_KEY);
                });
        assertThat(calls.get()).isEqualTo(1);
    }

    @Test
    @DisplayName("MED-002: persistent 503 and timeout map to VIDEO_PROVIDER_UNAVAILABLE")
    void persistent503AndTimeoutMapToUnavailable() {
        String guid503 = "video-503";
        AtomicInteger calls503 = new AtomicInteger();
        server.createContext("/library/" + LIB_ID + "/videos/" + guid503, exchange -> {
            calls503.incrementAndGet();
            writeResponse(exchange, 503, "Service Unavailable");
        });

        assertThatThrownBy(() -> provider.getStatus(guid503))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.VIDEO_PROVIDER_UNAVAILABLE);
        assertThat(calls503.get()).isEqualTo(3); // 1 initial + 2 retries

        // Timeout test
        props.getVideo().getBunny().setReadTimeoutMs(150);
        props.getVideo().getBunny().setMaxRetries(0);
        String guidSlow = "video-timeout";
        server.createContext("/library/" + LIB_ID + "/videos/" + guidSlow, exchange -> {
            try {
                Thread.sleep(600);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            writeResponse(exchange, 200, "{}");
        });

        assertThatThrownBy(() -> provider.getStatus(guidSlow))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.VIDEO_PROVIDER_UNAVAILABLE);
    }

    @Test
    @DisplayName("MED-002: verifyWebhookSignature validates HMAC-SHA256 using Read-Only key and rejects tampering")
    void verifyWebhookSignatureUsesReadOnlyKeyAndRejectsTampering() throws Exception {
        byte[] rawBody = "{\"VideoLibraryId\":816383,\"VideoGuid\":\"dac1131b-7b91-4628-8e45-4e1af7b5ed47\",\"Status\":4}"
                .getBytes(StandardCharsets.UTF_8);

        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(RO_KEY.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String validHex = HexFormat.of().formatHex(mac.doFinal(rawBody));

        assertThat(provider.verifyWebhookSignature(rawBody, validHex)).isTrue();
        assertThat(provider.verifyWebhookSignature(rawBody, validHex.toUpperCase())).isTrue();

        byte[] tamperedBody = "{\"VideoLibraryId\":816383,\"VideoGuid\":\"dac1131b-7b91-4628-8e45-4e1af7b5ed47\",\"Status\":5}"
                .getBytes(StandardCharsets.UTF_8);
        assertThat(provider.verifyWebhookSignature(tamperedBody, validHex)).isFalse();
        assertThat(provider.verifyWebhookSignature(rawBody, "invalid-sig")).isFalse();
        assertThat(provider.verifyWebhookSignature(rawBody, null)).isFalse();
    }

    @Test
    @DisplayName("MED-002: rejects path-traversal or malformed providerVideoId before making HTTP call")
    void rejectsPathTraversalVideoIds() {
        assertThatThrownBy(() -> provider.getStatus("../other-library/123"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> provider.createPlayback(CreatePlaybackCommand.of("abc?token=x", Duration.ofHours(1), "u1")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static String sha256Hex(String value) throws Exception {
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(hash);
    }

    private static void writeResponse(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }
}
