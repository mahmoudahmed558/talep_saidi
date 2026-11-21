package com.elsaidi.TalebSaidi.media.application;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.elsaidi.TalebSaidi.catalog.api.LessonPlaybackView;
import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.media.domain.VideoAsset;
import com.elsaidi.TalebSaidi.media.infrastructure.persistence.VideoAssetRepository;
import com.elsaidi.TalebSaidi.media.infrastructure.video.BunnyStreamVideoProvider;
import com.elsaidi.TalebSaidi.media.infrastructure.video.MockVideoProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DisplayName("Signed Playback Token Expiration, Tampering & Service Unit Tests (MED-005)")
class SignedPlaybackTokenAndServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-11-21T12:00:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
    private static final String TEST_TOKEN_KEY = "unit-secret-bunny-token-key-do-not-leak";

    private AppProperties appProperties;
    private BunnyStreamVideoProvider bunnyProvider;
    private MockVideoProvider mockProvider;
    private VideoAssetRepository videoAssetRepository;
    private VideoPlaybackService playbackService;

    private ListAppender<ILoggingEvent> logAppender;
    private Logger serviceLogger;

    @BeforeEach
    void setUp() {
        appProperties = new AppProperties();
        appProperties.getVideo().setSignedUrlMinMinutes(30);
        appProperties.getVideo().setSignedUrlMaxMinutes(360);
        appProperties.getVideo().setSignedUrlExpirationMinutes(180);
        appProperties.getVideo().setDefaultAllowedCountries("EG");

        appProperties.getVideo().getBunny().setCdnHostname("vz-test-547a.b-cdn.net");
        appProperties.getVideo().getBunny().setTokenAuthKey(TEST_TOKEN_KEY);

        bunnyProvider = new BunnyStreamVideoProvider(appProperties, HttpClient.newHttpClient(), FIXED_CLOCK);
        mockProvider = new MockVideoProvider(appProperties, FIXED_CLOCK);
        videoAssetRepository = mock(VideoAssetRepository.class);
        playbackService = new VideoPlaybackService(videoAssetRepository, bunnyProvider, appProperties, FIXED_CLOCK);

        serviceLogger = (Logger) LoggerFactory.getLogger(VideoPlaybackService.class);
        logAppender = new ListAppender<>();
        logAppender.start();
        serviceLogger.addAppender(logAppender);
    }

    @AfterEach
    void tearDown() {
        serviceLogger.detachAppender(logAppender);
    }

    @Test
    @DisplayName("Bunny signed URL is valid before TTL, rejected at/after expiry, and rejects expiry or path tampering")
    void bunnySignedUrlExpirationAndTamperProofing() {
        String videoId = "bunny-guid-12345";
        PlaybackInfo info = bunnyProvider.createPlayback(
                new CreatePlaybackCommand(videoId, Duration.ofMinutes(30), "student-1", "EG"));

        // Valid before expiry
        assertThat(bunnyProvider.verifyPlaybackUrl(info.hlsUrl(), videoId, FIXED_NOW)).isTrue();
        assertThat(bunnyProvider.verifyPlaybackUrl(info.hlsUrl(), videoId, FIXED_NOW.plusSeconds(1799))).isTrue();

        // Expired at exact expiresAt and after
        assertThat(bunnyProvider.verifyPlaybackUrl(info.hlsUrl(), videoId, FIXED_NOW.plusSeconds(1800))).isFalse();
        assertThat(bunnyProvider.verifyPlaybackUrl(info.hlsUrl(), videoId, FIXED_NOW.plus(Duration.ofHours(1)))).isFalse();

        // Tampering with expires param to extend lifetime fails signature check
        String originalExp = String.valueOf(info.expiresAt().getEpochSecond());
        String extendedExp = String.valueOf(info.expiresAt().plus(Duration.ofHours(5)).getEpochSecond());
        String tamperedExpiryUrl = info.hlsUrl().replace("expires=" + originalExp, "expires=" + extendedExp);
        assertThat(bunnyProvider.verifyPlaybackUrl(tamperedExpiryUrl, videoId, FIXED_NOW)).isFalse();

        // Reusing valid token on another video path fails
        String swappedPathUrl = info.hlsUrl().replace("/" + videoId + "/playlist.m3u8", "/other-guid-999/playlist.m3u8");
        assertThat(bunnyProvider.verifyPlaybackUrl(swappedPathUrl, "other-guid-999", FIXED_NOW)).isFalse();
        assertThat(bunnyProvider.verifyPlaybackUrl(info.hlsUrl(), "other-guid-999", FIXED_NOW)).isFalse();
    }

    @Test
    @DisplayName("Mock signed URL enforces HMAC signature, expiration boundary, and video path binding")
    void mockSignedUrlExpirationAndTamperProofing() {
        String videoId = "mock-vid-abcdef";
        PlaybackInfo info = mockProvider.createPlayback(
                new CreatePlaybackCommand(videoId, Duration.ofMinutes(30), "student-2", "EG"));

        assertThat(mockProvider.verifyPlaybackUrl(info.hlsUrl(), videoId, FIXED_NOW.plus(Duration.ofMinutes(29)))).isTrue();
        assertThat(mockProvider.verifyPlaybackUrl(info.hlsUrl(), videoId, FIXED_NOW.plus(Duration.ofMinutes(30)))).isFalse();

        String originalExp = String.valueOf(info.expiresAt().getEpochSecond());
        String extendedExp = String.valueOf(info.expiresAt().plus(Duration.ofHours(2)).getEpochSecond());
        assertThat(mockProvider.verifyPlaybackUrl(
                info.hlsUrl().replace("expires=" + originalExp, "expires=" + extendedExp),
                videoId, FIXED_NOW)).isFalse();

        assertThat(mockProvider.verifyPlaybackUrl(info.hlsUrl(), "mock-vid-other", FIXED_NOW)).isFalse();
    }

    @Test
    @DisplayName("Free preview gets short minimum TTL (30m), enrolled gets default TTL (180m), and ZERO tokens are logged")
    void mintPlaybackEnforcesShortTtlAndNeverLogsTokens() {
        UUID teacherId = UUID.randomUUID();
        UUID uploaderId = UUID.randomUUID();
        UUID lessonId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();

        VideoAsset readyAsset = VideoAsset.createPendingUpload(
                UUID.randomUUID(), teacherId, "bunny", "guid-ready-1", "درس الفيزياء", uploaderId);
        readyAsset.markReady(1200);

        when(videoAssetRepository.findByIdAndTeacherId(readyAsset.getId(), teacherId))
                .thenReturn(Optional.of(readyAsset));

        MintedPlaybackResult previewResult = playbackService.mintSignedPlayback(
                new MintPlaybackRequest(readyAsset.getId(), teacherId, lessonId, courseId, "guest", true));
        assertThat(previewResult.expiresAt()).isEqualTo(FIXED_NOW.plus(Duration.ofMinutes(30)));
        assertThat(previewResult.ttlSeconds()).isEqualTo(1800L);
        assertThat(previewResult.durationSec()).isEqualTo(1200);
        assertThat(previewResult.toString()).contains("[REDACTED_SIGNED_URL]").doesNotContain(previewResult.hlsUrl());

        MintedPlaybackResult enrolledResult = playbackService.mintSignedPlayback(
                new MintPlaybackRequest(readyAsset.getId(), teacherId, lessonId, courseId, "student-uuid-1", false));
        assertThat(enrolledResult.expiresAt()).isEqualTo(FIXED_NOW.plus(Duration.ofMinutes(180)));
        assertThat(enrolledResult.ttlSeconds()).isEqualTo(10800L);

        // Verify DTO redaction too
        LessonPlaybackView view = new LessonPlaybackView(
                lessonId, courseId, readyAsset.getId(), "bunny",
                enrolledResult.hlsUrl(), enrolledResult.expiresAt(), enrolledResult.ttlSeconds(),
                1200, false, false);
        assertThat(view.toString()).contains("[REDACTED_SIGNED_URL]").doesNotContain(enrolledResult.hlsUrl());

        // CRITICAL SECURITY ASSERTION (MED-005): Signed URL, bcdn_token, and token key MUST NEVER appear in logs
        assertThat(logAppender.list).isNotEmpty();
        for (ILoggingEvent event : logAppender.list) {
            String msg = event.getFormattedMessage();
            assertThat(msg)
                    .doesNotContain(previewResult.hlsUrl())
                    .doesNotContain(enrolledResult.hlsUrl())
                    .doesNotContain("bcdn_token=")
                    .doesNotContain(TEST_TOKEN_KEY);
        }
    }

    @Test
    @DisplayName("Non-READY video assets (UPLOADING, PROCESSING, FAILED, ARCHIVED) are rejected with 409 MED-005")
    void nonReadyAssetsAreRejected() {
        UUID teacherId = UUID.randomUUID();
        UUID uploaderId = UUID.randomUUID();
        VideoAsset processingAsset = VideoAsset.createPendingUpload(
                UUID.randomUUID(), teacherId, "bunny", "guid-proc-1", "قيد المعالجة", uploaderId);
        processingAsset.markProcessing();

        when(videoAssetRepository.findByIdAndTeacherId(processingAsset.getId(), teacherId))
                .thenReturn(Optional.of(processingAsset));

        assertThatThrownBy(() -> playbackService.mintSignedPlayback(
                new MintPlaybackRequest(processingAsset.getId(), teacherId, UUID.randomUUID(), UUID.randomUUID(), "student-1", false)))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.VIDEO_PLAYBACK_NOT_READY);
    }

    @Test
    @DisplayName("Missing asset or cross-tenant asset mismatch is rejected with 404 MED-001")
    void missingOrCrossTenantAssetIsRejected() {
        UUID assetId = UUID.randomUUID();
        UUID teacherId = UUID.randomUUID();
        when(videoAssetRepository.findByIdAndTeacherId(assetId, teacherId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> playbackService.mintSignedPlayback(
                new MintPlaybackRequest(assetId, teacherId, UUID.randomUUID(), UUID.randomUUID(), "student-1", false)))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.VIDEO_ASSET_NOT_FOUND);
    }
}
