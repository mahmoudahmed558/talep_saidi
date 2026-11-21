package com.elsaidi.TalebSaidi.media.application;

import com.elsaidi.TalebSaidi.common.audit.AuditTrailPublisher;
import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.media.domain.VideoAsset;
import com.elsaidi.TalebSaidi.media.infrastructure.persistence.VideoAssetRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Scheduled safety-net reconciler that polls the active video provider for any video assets
 * left in {@code UPLOADING} or {@code PROCESSING} states longer than the configured threshold (MED-004).
 *
 * <p>Protects against missed webhooks, temporary provider delivery outages, or client disconnects
 * during encoding, ensuring video assets reach terminal states (READY / FAILED) reliably.</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class StaleVideoProcessingSafetyNet {

    private final VideoAssetRepository videoAssetRepository;
    private final VideoProvider videoProvider;
    private final AuditTrailPublisher auditTrailPublisher;
    private final AppProperties appProperties;

    private static final List<VideoProcessingStatus> PENDING_STATUSES =
            List.of(VideoProcessingStatus.UPLOADING, VideoProcessingStatus.PROCESSING);

    /**
     * Polls the provider periodically to reconcile stale in-flight transcode jobs.
     */
    @Scheduled(
            fixedDelayString = "${app.video.stale-check-interval-ms:1800000}",
            initialDelay = 60000
    )
    @Transactional
    public void reconcileStaleVideos() {
        long cutoffMinutes = Math.max(5, appProperties.getVideo().getStaleCutoffMinutes());
        Instant cutoff = Instant.now().minus(Duration.ofMinutes(cutoffMinutes));

        List<VideoAsset> staleAssets = videoAssetRepository.findByStatusInAndCreatedAtBefore(PENDING_STATUSES, cutoff);
        if (staleAssets.isEmpty()) {
            log.trace("Video safety net check: 0 stale assets found before {}", cutoff);
            return;
        }

        log.info("Video safety net check: found {} stale assets pending reconciliation before {}",
                staleAssets.size(), cutoff);

        for (VideoAsset asset : staleAssets) {
            reconcileSingleAsset(asset);
        }
    }

    /**
     * Reconciles a single pending video asset against the external provider status.
     */
    public void reconcileSingleAsset(VideoAsset asset) {
        try {
            VideoStatusInfo remoteStatus = videoProvider.getStatus(asset.getProviderVideoId());
            if (remoteStatus == null) {
                log.warn("Video safety net: provider returned null status for assetId={} providerVideoId={}",
                        asset.getId(), asset.getProviderVideoId());
                return;
            }

            switch (remoteStatus.status()) {
                case READY -> {
                    int duration = remoteStatus.durationSec() != null ? Math.max(0, remoteStatus.durationSec()) : 0;
                    asset.markReady(duration);
                    videoAssetRepository.save(asset);

                    auditTrailPublisher.publishAs(
                            asset.getUploadedBy(),
                            "SAFETY_NET",
                            "VIDEO_PROCESSING_READY",
                            "VIDEO_ASSET",
                            asset.getId().toString(),
                            Map.of(
                                    "providerVideoId", asset.getProviderVideoId(),
                                    "durationSec", duration,
                                    "reconciledBy", "SAFETY_NET"
                            )
                    );
                    log.info("Video safety net: reconciled assetId={} to READY (duration={}s)", asset.getId(), duration);
                }

                case FAILED -> {
                    String reason = remoteStatus.failureReason() != null
                            ? remoteStatus.failureReason()
                            : "Encoding failed at provider (detected by safety net)";
                    asset.markFailed(reason);
                    videoAssetRepository.save(asset);

                    auditTrailPublisher.publishAs(
                            asset.getUploadedBy(),
                            "SAFETY_NET",
                            "VIDEO_PROCESSING_FAILED",
                            "VIDEO_ASSET",
                            asset.getId().toString(),
                            Map.of(
                                    "providerVideoId", asset.getProviderVideoId(),
                                    "failureReason", reason,
                                    "reconciledBy", "SAFETY_NET"
                            )
                    );
                    log.warn("Video safety net: reconciled assetId={} to FAILED (reason='{}')", asset.getId(), reason);
                }

                case PROCESSING -> {
                    if (asset.getStatus() == VideoProcessingStatus.UPLOADING) {
                        asset.markProcessing();
                        videoAssetRepository.save(asset);
                        log.info("Video safety net: reconciled assetId={} to PROCESSING", asset.getId());
                    }
                    // If stuck processing for more than 4 hours, mark as FAILED
                    if (asset.getCreatedAt().isBefore(Instant.now().minus(Duration.ofHours(4)))) {
                        String timeoutReason = "Transcoding timed out after 4 hours without completion";
                        asset.markFailed(timeoutReason);
                        videoAssetRepository.save(asset);
                        log.warn("Video safety net: assetId={} timed out after 4h; marked FAILED", asset.getId());
                    }
                }

                default -> {
                    // Still uploading; if older than 24 hours, mark as expired/failed
                    if (asset.getCreatedAt().isBefore(Instant.now().minus(Duration.ofHours(24)))) {
                        asset.markFailed("Upload ticket expired without upload completion");
                        videoAssetRepository.save(asset);
                        log.warn("Video safety net: assetId={} abandoned for 24h; marked FAILED", asset.getId());
                    }
                }
            }
        } catch (Exception ex) {
            log.error("Video safety net error while reconciling assetId={} providerVideoId={}: {}",
                    asset.getId(), asset.getProviderVideoId(), ex.getMessage());
        }
    }
}
