package com.elsaidi.TalebSaidi.media.application;

import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.media.domain.VideoAsset;
import com.elsaidi.TalebSaidi.media.infrastructure.persistence.VideoAssetRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Public application-layer service in {@code media.application} responsible for validating video asset
 * ownership & {@code READY} state, minting short-lived signed HLS playback URLs bounded by enrollment
 * expiration via {@link VideoProvider}, and registering active media sessions for immediate revocation
 * (MED-005, LRN-004, D-005, ADR-006 / D-027).
 *
 * <p><strong>Security invariants:</strong>
 * <ul>
 *   <li>Strictly vendor-agnostic (uses {@link VideoProvider} SPI only — enforced by ArchUnit).</li>
 *   <li>Verifies asset tenant ownership ({@code teacherId}) and {@link VideoProcessingStatus#READY} state.</li>
 *   <li>Enforces short TTL (minimum window for free previews; bounded window clamped by enrollment expiry).</li>
 *   <li>Registers active playback sessions for cache invalidation & provider-side revocation (LRN-004).</li>
 *   <li>Never logs signed playback URLs, tokens, or provider credentials.</li>
 * </ul>
 * </p>
 */
@Slf4j
@Service
public class VideoPlaybackService {

    private final VideoAssetRepository videoAssetRepository;
    private final VideoProvider videoProvider;
    private final AppProperties appProperties;
    private final ActiveMediaSessionRegistry activeMediaSessionRegistry;
    private volatile Clock clock;

    @Autowired
    public VideoPlaybackService(
            VideoAssetRepository videoAssetRepository,
            VideoProvider videoProvider,
            AppProperties appProperties,
            ActiveMediaSessionRegistry activeMediaSessionRegistry) {
        this(videoAssetRepository, videoProvider, appProperties, activeMediaSessionRegistry, Clock.systemUTC());
    }

    public VideoPlaybackService(
            VideoAssetRepository videoAssetRepository,
            VideoProvider videoProvider,
            AppProperties appProperties,
            Clock clock) {
        this(videoAssetRepository, videoProvider, appProperties, new ActiveMediaSessionRegistry((org.springframework.data.redis.core.StringRedisTemplate) null, appProperties), clock);
    }

    public VideoPlaybackService(
            VideoAssetRepository videoAssetRepository,
            VideoProvider videoProvider,
            AppProperties appProperties,
            ActiveMediaSessionRegistry activeMediaSessionRegistry,
            Clock clock) {
        this.videoAssetRepository = Objects.requireNonNull(videoAssetRepository, "videoAssetRepository must not be null");
        this.videoProvider = Objects.requireNonNull(videoProvider, "videoProvider must not be null");
        this.appProperties = Objects.requireNonNull(appProperties, "appProperties must not be null");
        this.activeMediaSessionRegistry = Objects.requireNonNull(activeMediaSessionRegistry, "activeMediaSessionRegistry must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Transactional(readOnly = true)
    public MintedPlaybackResult mintSignedPlayback(MintPlaybackRequest request) {
        Objects.requireNonNull(request, "request must not be null");

        VideoAsset asset = videoAssetRepository.findByIdAndTeacherId(request.videoAssetId(), request.expectedTeacherId())
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.VIDEO_ASSET_NOT_FOUND,
                        "Video asset not found"));

        if (asset.getStatus() != VideoProcessingStatus.READY) {
            throw new BusinessException(
                    ErrorCode.VIDEO_PLAYBACK_NOT_READY,
                    "Video is not ready for playback yet");
        }

        Instant beforeMint = clock.instant();
        if (!request.freePreview() && request.enrollmentExpiresAt() != null && !request.enrollmentExpiresAt().isAfter(beforeMint)) {
            throw new BusinessException(ErrorCode.ENROLLMENT_REQUIRED, "Course enrollment has expired");
        }

        AppProperties.VideoProperties vp = appProperties.getVideo();
        long targetMinutes = request.freePreview()
                ? Math.max(1, vp.getSignedUrlMinMinutes())
                : Math.max(1, vp.getSignedUrlExpirationMinutes());

        CreatePlaybackCommand cmd = new CreatePlaybackCommand(
                asset.getProviderVideoId(),
                Duration.ofMinutes(targetMinutes),
                request.viewerRef(),
                vp.getDefaultAllowedCountries(),
                request.freePreview() ? null : request.enrollmentExpiresAt()
        );

        PlaybackInfo playbackInfo = videoProvider.createPlayback(cmd);
        long ttlSeconds = Math.max(0L, Duration.between(beforeMint, playbackInfo.expiresAt()).getSeconds());

        if (!request.freePreview()) {
            UUID viewerUuid = parseUuidOrNull(request.viewerRef());
            if (viewerUuid != null) {
                activeMediaSessionRegistry.registerActivePlaybackSession(
                        viewerUuid,
                        request.courseId(),
                        asset.getProviderVideoId(),
                        playbackInfo.expiresAt());
            }
        }

        // Security invariant (MED-005): NEVER log hlsUrl or any signed token component
        log.info("MEDIA_EVENT=PLAYBACK_AUTHORIZED assetId={} lessonId={} courseId={} viewerRef={} freePreview={} provider={} expiresAt={}",
                asset.getId(),
                request.lessonId(),
                request.courseId(),
                request.viewerRef(),
                request.freePreview(),
                playbackInfo.providerName(),
                playbackInfo.expiresAt());

        return new MintedPlaybackResult(
                asset.getId(),
                playbackInfo.providerName(),
                playbackInfo.hlsUrl(),
                playbackInfo.expiresAt(),
                ttlSeconds,
                asset.getDurationSec(),
                playbackInfo.perSegmentUserIdentityEnforced()
        );
    }

    private static UUID parseUuidOrNull(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(raw.trim());
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }
}
