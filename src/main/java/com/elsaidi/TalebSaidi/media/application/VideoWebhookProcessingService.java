package com.elsaidi.TalebSaidi.media.application;

import com.elsaidi.TalebSaidi.common.audit.AuditTrailPublisher;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.media.domain.VideoAsset;
import com.elsaidi.TalebSaidi.media.infrastructure.persistence.VideoAssetRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.util.Map;
import java.util.Optional;

/**
 * Handles incoming provider transcoding webhooks idempotently and securely (MED-004).
 *
 * <p><strong>Guarantees:</strong>
 * <ul>
 *   <li>Strict cryptographic signature verification using HMAC-SHA256 over raw payload bytes.</li>
 *   <li>Idempotency: duplicated webhooks never corrupt database state or trigger duplicate side effects.</li>
 *   <li>Out-of-order event resilience: late 'PROCESSING' or 'FAILED' events never demote an already {@code READY} asset.</li>
 *   <li>Audit trails written on all terminal transcode state transitions (READY/FAILED).</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class VideoWebhookProcessingService {

    private final VideoProvider videoProvider;
    private final VideoAssetRepository videoAssetRepository;
    private final AuditTrailPublisher auditTrailPublisher;
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    /**
     * Processes an incoming raw video webhook payload.
     *
     * @param rawPayload      the raw HTTP request body bytes (for HMAC signature calculation)
     * @param signatureHeader the provider signature header (e.g. X-BunnyStream-Signature)
     * @return summary of action taken (PROCESSED_READY, PROCESSED_FAILED, PROCESSED_PROGRESS, IGNORED_DUPLICATE, UNKNOWN_ASSET)
     */
    @Transactional
    public WebhookOutcome processWebhook(byte[] rawPayload, String signatureHeader) {
        if (rawPayload == null || rawPayload.length == 0) {
            log.warn("Video webhook rejected: empty payload received");
            throw new BusinessException(ErrorCode.VIDEO_WEBHOOK_SIGNATURE_INVALID, "Missing webhook payload");
        }

        // 1. Verify cryptographic signature via configured provider SPI
        boolean valid = videoProvider.verifyWebhookSignature(rawPayload, signatureHeader);
        if (!valid) {
            log.warn("Video webhook rejected: invalid signature header='{}'", signatureHeader);
            throw new BusinessException(ErrorCode.VIDEO_WEBHOOK_SIGNATURE_INVALID, "Invalid video webhook signature");
        }

        // 2. Parse payload JSON (supports both Bunny Stream schema and normalized schema)
        NormalizedWebhookEvent event = parsePayload(rawPayload);
        if (event == null || event.providerVideoId() == null || event.providerVideoId().isBlank()) {
            log.warn("Video webhook ignored: unable to extract providerVideoId from payload");
            return WebhookOutcome.IGNORED_INVALID_PAYLOAD;
        }

        // 3. Locate the corresponding video asset
        Optional<VideoAsset> optionalAsset = videoAssetRepository.findByProviderVideoId(event.providerVideoId());
        if (optionalAsset.isEmpty()) {
            log.warn("Video webhook received for unknown providerVideoId='{}' (safe no-op ack)", event.providerVideoId());
            return WebhookOutcome.UNKNOWN_ASSET;
        }

        VideoAsset asset = optionalAsset.get();

        // 4. Handle idempotency and state transitions
        switch (event.targetStatus()) {
            case READY -> {
                if (asset.getStatus() == VideoProcessingStatus.READY) {
                    log.info("Duplicate READY webhook received for providerVideoId='{}' (assetId={}); no-op",
                            asset.getProviderVideoId(), asset.getId());
                    return WebhookOutcome.IGNORED_DUPLICATE;
                }

                // If duration is not in webhook payload, query provider status for exact duration and metadata
                int duration = event.durationSec() != null ? event.durationSec() : fetchDurationFromProvider(asset.getProviderVideoId());
                asset.markReady(duration);
                videoAssetRepository.save(asset);

                auditTrailPublisher.publishAs(
                        asset.getUploadedBy(),
                        "SYSTEM",
                        "VIDEO_PROCESSING_READY",
                        "VIDEO_ASSET",
                        asset.getId().toString(),
                        Map.of(
                                "providerVideoId", asset.getProviderVideoId(),
                                "durationSec", asset.getDurationSec() != null ? asset.getDurationSec() : 0,
                                "teacherId", asset.getTeacherId().toString()
                        )
                );
                log.info("Video asset marked READY: assetId={} providerVideoId={} duration={}s",
                        asset.getId(), asset.getProviderVideoId(), asset.getDurationSec());
                return WebhookOutcome.PROCESSED_READY;
            }

            case FAILED -> {
                if (asset.getStatus() == VideoProcessingStatus.READY) {
                    log.warn("Out-of-order FAILED webhook received for ALREADY READY assetId={} providerVideoId='{}'; rejected downgrade",
                            asset.getId(), asset.getProviderVideoId());
                    return WebhookOutcome.IGNORED_OUT_OF_ORDER;
                }
                if (asset.getStatus() == VideoProcessingStatus.FAILED) {
                    log.info("Duplicate FAILED webhook received for providerVideoId='{}' (assetId={}); no-op",
                            asset.getProviderVideoId(), asset.getId());
                    return WebhookOutcome.IGNORED_DUPLICATE;
                }

                String reason = event.failureReason() != null ? event.failureReason() : "Transcoding failed at provider";
                asset.markFailed(reason);
                videoAssetRepository.save(asset);

                auditTrailPublisher.publishAs(
                        asset.getUploadedBy(),
                        "SYSTEM",
                        "VIDEO_PROCESSING_FAILED",
                        "VIDEO_ASSET",
                        asset.getId().toString(),
                        Map.of(
                                "providerVideoId", asset.getProviderVideoId(),
                                "failureReason", reason,
                                "teacherId", asset.getTeacherId().toString()
                        )
                );
                log.warn("Video asset marked FAILED: assetId={} providerVideoId={} reason='{}'",
                        asset.getId(), asset.getProviderVideoId(), reason);
                return WebhookOutcome.PROCESSED_FAILED;
            }

            case PROCESSING -> {
                if (asset.getStatus() == VideoProcessingStatus.READY || asset.getStatus() == VideoProcessingStatus.FAILED) {
                    log.info("Out-of-order PROCESSING webhook received for terminal state assetId={} (status={}); ignored",
                            asset.getId(), asset.getStatus());
                    return WebhookOutcome.IGNORED_OUT_OF_ORDER;
                }
                asset.markProcessing();
                videoAssetRepository.save(asset);
                return WebhookOutcome.PROCESSED_PROGRESS;
            }

            default -> {
                return WebhookOutcome.IGNORED_UNKNOWN_STATUS;
            }
        }
    }

    private int fetchDurationFromProvider(String providerVideoId) {
        try {
            VideoStatusInfo status = videoProvider.getStatus(providerVideoId);
            return status.durationSec() != null ? Math.max(0, status.durationSec()) : 0;
        } catch (Exception ex) {
            log.warn("Failed to fetch remote duration for providerVideoId='{}': {}", providerVideoId, ex.getMessage());
            return 0;
        }
    }

    private NormalizedWebhookEvent parsePayload(byte[] rawPayload) {
        try {
            JsonNode root = OBJECT_MAPPER.readTree(rawPayload);

            // 1. Check Bunny Stream schema: { VideoGuid, VideoLibraryId, Status, StatusDescription, Error }
            if (root.has("VideoGuid")) {
                String videoGuid = root.path("VideoGuid").asText().trim();
                int statusCode = root.path("Status").asInt(-1);
                String error = root.hasNonNull("Error") ? root.path("Error").asText() : null;

                VideoProcessingStatus targetStatus;
                switch (statusCode) {
                    case 4 -> targetStatus = VideoProcessingStatus.READY; // Finished
                    case 5, 6 -> targetStatus = VideoProcessingStatus.FAILED; // Error / UploadFailed
                    case 0, 1 -> targetStatus = VideoProcessingStatus.UPLOADING;
                    case 2, 3 -> targetStatus = VideoProcessingStatus.PROCESSING; // Transcoding
                    default -> targetStatus = VideoProcessingStatus.PROCESSING;
                }
                return new NormalizedWebhookEvent(videoGuid, targetStatus, null, error);
            }

            // 2. Check normalized schema: { providerVideoId, status, durationSec, failureReason }
            String providerVideoId = root.hasNonNull("providerVideoId")
                    ? root.path("providerVideoId").asText().trim()
                    : root.path("videoId").asText("").trim();

            String statusStr = root.hasNonNull("status") ? root.path("status").asText().trim().toUpperCase() : "";
            VideoProcessingStatus targetStatus = switch (statusStr) {
                case "READY", "FINISHED", "COMPLETED", "SUCCESS" -> VideoProcessingStatus.READY;
                case "FAILED", "ERROR", "UPLOAD_FAILED" -> VideoProcessingStatus.FAILED;
                case "CANCELED", "CANCELLED" -> VideoProcessingStatus.CANCELED;
                case "UPLOADING" -> VideoProcessingStatus.UPLOADING;
                default -> VideoProcessingStatus.PROCESSING;
            };

            Integer durationSec = null;
            if (root.hasNonNull("durationSec")) {
                durationSec = root.path("durationSec").asInt();
            } else if (root.hasNonNull("duration")) {
                durationSec = root.path("duration").asInt();
            }

            String reason = root.hasNonNull("failureReason")
                    ? root.path("failureReason").asText()
                    : (root.hasNonNull("error") ? root.path("error").asText() : null);

            return new NormalizedWebhookEvent(providerVideoId, targetStatus, durationSec, reason);
        } catch (IOException ex) {
            log.error("Failed to parse video webhook JSON payload: {}", ex.getMessage());
            return null;
        }
    }

    public enum WebhookOutcome {
        PROCESSED_READY,
        PROCESSED_FAILED,
        PROCESSED_PROGRESS,
        IGNORED_DUPLICATE,
        IGNORED_OUT_OF_ORDER,
        IGNORED_INVALID_PAYLOAD,
        IGNORED_UNKNOWN_STATUS,
        UNKNOWN_ASSET
    }

    private record NormalizedWebhookEvent(
            String providerVideoId,
            VideoProcessingStatus targetStatus,
            Integer durationSec,
            String failureReason
    ) {
    }
}
