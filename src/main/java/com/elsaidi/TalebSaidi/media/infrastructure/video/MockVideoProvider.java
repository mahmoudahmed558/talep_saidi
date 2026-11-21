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
import com.elsaidi.TalebSaidi.media.application.VideoProvider;
import com.elsaidi.TalebSaidi.media.application.VideoStatusInfo;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Deterministic in-memory {@link VideoProvider} adapter for local development and automated test suites
 * when {@code app.video.provider=mock} (MED-002, D-005).
 */
@Slf4j
@Component("mockVideoProvider")
public class MockVideoProvider implements VideoProvider {

    public static final String PROVIDER_NAME = "mock";
    private static final String MOCK_WEBHOOK_SECRET = "mock-video-webhook-secret-local-only";
    private static final HexFormat LOWER_HEX = HexFormat.of();

    private final AppProperties appProperties;
    private final Clock clock;
    private final Map<String, MockAssetRecord> assets = new ConcurrentHashMap<>();

    @Autowired
    public MockVideoProvider(AppProperties appProperties) {
        this(appProperties, Clock.systemUTC());
    }

    public MockVideoProvider(AppProperties appProperties, Clock clock) {
        this.appProperties = Objects.requireNonNull(appProperties, "appProperties must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Override
    public String getProviderName() {
        return PROVIDER_NAME;
    }

    @Override
    public UploadTicket createUpload(CreateUploadCommand command) {
        Objects.requireNonNull(command, "command must not be null");

        String providerVideoId = "mock-vid-" + UUID.randomUUID();
        Duration ttl = command.ticketTtl() != null
                ? command.ticketTtl()
                : Duration.ofMinutes(Math.max(5, appProperties.getVideo().getUploadTicketExpirationMinutes()));
        Instant expiresAt = clock.instant().plus(ttl);

        assets.put(providerVideoId, new MockAssetRecord(
                providerVideoId,
                VideoProcessingStatus.UPLOADING,
                0,
                null,
                command.expectedSizeBytes(),
                List.of(),
                null
        ));

        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("X-Mock-Upload-Token", "mock-sig-" + providerVideoId);
        headers.put("X-Mock-Upload-Expire", String.valueOf(expiresAt.getEpochSecond()));

        log.info("[VIDEO_MOCK] Created mock direct upload ticket: providerVideoId={} expiresAt={}",
                providerVideoId, expiresAt);

        return new UploadTicket(
                PROVIDER_NAME,
                providerVideoId,
                UploadProtocol.TUS,
                "https://mock-video.local/tus/" + providerVideoId,
                expiresAt,
                headers
        );
    }

    @Override
    public VideoStatusInfo getStatus(String providerVideoId) {
        MockAssetRecord asset = requireAsset(providerVideoId);
        return new VideoStatusInfo(
                PROVIDER_NAME,
                asset.providerVideoId(),
                asset.status(),
                asset.encodeProgressPercent(),
                asset.durationSec(),
                asset.storageSizeBytes(),
                asset.availableResolutions(),
                asset.failureReason()
        );
    }

    @Override
    public PlaybackInfo createPlayback(CreatePlaybackCommand command) {
        Objects.requireNonNull(command, "command must not be null");
        String id = command.providerVideoId();
        AppProperties.VideoProperties vp = appProperties.getVideo();
        Duration minTtl = Duration.ofMinutes(Math.max(1, vp.getSignedUrlMinMinutes()));
        Duration maxTtl = Duration.ofMinutes(Math.max(vp.getSignedUrlMinMinutes(), vp.getSignedUrlMaxMinutes()));
        Duration target = command.requestedTtl() != null
                ? command.requestedTtl()
                : Duration.ofMinutes(Math.max(1, vp.getSignedUrlExpirationMinutes()));
        if (target.compareTo(minTtl) < 0) {
            target = minTtl;
        } else if (target.compareTo(maxTtl) > 0) {
            target = maxTtl;
        }

        Instant expiresAt = clock.instant().plus(target);
        String country = command.allowedCountryCode() != null
                ? command.allowedCountryCode()
                : vp.getDefaultAllowedCountries();
        String hlsUrl = "https://mock-cdn.local/signed/" + id + "/playlist.m3u8"
                + "?token=mock-tok-" + expiresAt.getEpochSecond()
                + "&expires=" + expiresAt.getEpochSecond()
                + (country != null && !country.isBlank() ? "&country=" + country.trim().toUpperCase() : "");

        return new PlaybackInfo(PROVIDER_NAME, id, hlsUrl, expiresAt, false);
    }

    @Override
    public void delete(String providerVideoId) {
        if (providerVideoId == null || providerVideoId.isBlank()) {
            throw new IllegalArgumentException("providerVideoId must not be blank");
        }
        assets.remove(providerVideoId.trim());
    }

    @Override
    public VideoArchiveResult archive(String providerVideoId) {
        MockAssetRecord existing = requireAsset(providerVideoId);
        assets.put(existing.providerVideoId(), new MockAssetRecord(
                existing.providerVideoId(),
                VideoProcessingStatus.ARCHIVED,
                existing.encodeProgressPercent(),
                existing.durationSec(),
                existing.storageSizeBytes(),
                existing.availableResolutions(),
                existing.failureReason()
        ));
        return new VideoArchiveResult(
                PROVIDER_NAME,
                existing.providerVideoId(),
                true,
                clock.instant(),
                "Archived in local mock store"
        );
    }

    @Override
    public boolean verifyWebhookSignature(byte[] rawPayload, String signatureHeader) {
        if (rawPayload == null || rawPayload.length == 0 || signatureHeader == null || signatureHeader.isBlank()) {
            return false;
        }
        String expected = signMockWebhook(rawPayload);
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                signatureHeader.trim().toLowerCase().getBytes(StandardCharsets.UTF_8)
        );
    }

    /**
     * Test/dev helper to simulate encoding completion or failure in local runs.
     */
    public void simulateState(
            String providerVideoId,
            VideoProcessingStatus status,
            Integer encodeProgress,
            Integer durationSec,
            Long storageSizeBytes,
            List<String> resolutions,
            String failureReason
    ) {
        MockAssetRecord existing = requireAsset(providerVideoId);
        assets.put(existing.providerVideoId(), new MockAssetRecord(
                existing.providerVideoId(),
                status,
                encodeProgress,
                durationSec,
                storageSizeBytes,
                resolutions == null ? List.of() : List.copyOf(resolutions),
                failureReason
        ));
    }

    public static String signMockWebhook(byte[] rawPayload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(MOCK_WEBHOOK_SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return LOWER_HEX.formatHex(mac.doFinal(rawPayload));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("HMAC-SHA256 unavailable", ex);
        }
    }

    public void clear() {
        assets.clear();
    }

    private MockAssetRecord requireAsset(String providerVideoId) {
        if (providerVideoId == null || providerVideoId.isBlank()) {
            throw new IllegalArgumentException("providerVideoId must not be blank");
        }
        MockAssetRecord record = assets.get(providerVideoId.trim());
        if (record == null) {
            throw new BusinessException(ErrorCode.VIDEO_ASSET_NOT_FOUND, "Mock video asset not found");
        }
        return record;
    }

    private record MockAssetRecord(
            String providerVideoId,
            VideoProcessingStatus status,
            Integer encodeProgressPercent,
            Integer durationSec,
            Long storageSizeBytes,
            List<String> availableResolutions,
            String failureReason
    ) {
    }
}
