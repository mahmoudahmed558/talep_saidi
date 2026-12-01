package com.elsaidi.TalebSaidi.media.application;

import com.elsaidi.TalebSaidi.common.audit.AuditTrailPublisher;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.security.TenantDatabaseSessionHelper;
import com.elsaidi.TalebSaidi.media.api.VideoAssetView;
import com.elsaidi.TalebSaidi.media.domain.VideoAsset;
import com.elsaidi.TalebSaidi.media.infrastructure.persistence.VideoAssetRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.InputStream;
import java.time.Instant;
import java.util.Map;

/**
 * Orchestrates local direct binary video uploads (with persistent {@code FAILED} recording on invalid/corrupt payloads)
 * and RFC 9110 {@code HTTP 206 Partial Content} Range streaming (Wave 04 — ISS-05B).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LocalVideoStreamingService {

    private static final int MAX_CHUNK_BYTES = 2 * 1024 * 1024; // 2 MB max slice per Range chunk

    private final LocalVideoBinaryGateway localVideoBinaryGateway;
    private final VideoAssetRepository videoAssetRepository;
    private final AuditTrailPublisher auditTrailPublisher;
    private final TenantDatabaseSessionHelper tenantDbSessionHelper;
    private final PlatformTransactionManager transactionManager;

    public VideoAssetView receiveBinaryUpload(
            String providerVideoId,
            long expiresUnix,
            String signature,
            String contentType,
            InputStream inputStream) {
        if (!localVideoBinaryGateway.verifyUploadSignature(providerVideoId, expiresUnix, signature)) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED, "Invalid or expired video upload signature");
        }

        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        VideoAsset asset = tx.execute(status -> {
            VideoAsset found = videoAssetRepository.findByProviderVideoId(providerVideoId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.VIDEO_ASSET_NOT_FOUND, "Video asset not found"));
            if (found.getStatus() == VideoProcessingStatus.CANCELED) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Video upload was canceled");
            }
            if (found.getStatus() == VideoProcessingStatus.READY) {
                throw new BusinessException(ErrorCode.CONCURRENCY_CONFLICT, "Video asset is already uploaded and READY");
            }
            tenantDbSessionHelper.bindTransactionTenant(found.getTeacherId());
            found.markProcessing();
            return videoAssetRepository.saveAndFlush(found);
        });

        try {
            VideoContainerMetadata metadata = localVideoBinaryGateway.storeAndValidateUpload(
                    providerVideoId, contentType, inputStream);

            VideoAsset ready = tx.execute(status -> {
                VideoAsset fresh = videoAssetRepository.findById(asset.getId())
                        .orElseThrow(() -> new BusinessException(ErrorCode.VIDEO_ASSET_NOT_FOUND));
                tenantDbSessionHelper.bindTransactionTenant(fresh.getTeacherId());
                if (fresh.getStatus() == VideoProcessingStatus.CANCELED) {
                    localVideoBinaryGateway.deleteStoredBinary(providerVideoId);
                    throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Video upload was canceled during transfer");
                }
                fresh.markReady(metadata.durationSec(), metadata.videoCodec(), metadata.sizeBytes());
                VideoAsset saved = videoAssetRepository.saveAndFlush(fresh);
                auditTrailPublisher.publishAs(
                        saved.getUploadedBy(),
                        "SYSTEM",
                        "VIDEO_PROCESSING_READY",
                        "VIDEO_ASSET",
                        saved.getId().toString(),
                        Map.of(
                                "providerVideoId", saved.getProviderVideoId(),
                                "durationSec", metadata.durationSec(),
                                "codec", metadata.videoCodec(),
                                "sizeBytes", metadata.sizeBytes(),
                                "teacherId", saved.getTeacherId().toString()
                        )
                );
                return saved;
            });
            return VideoAssetView.fromEntity(ready);
        } catch (RuntimeException ex) {
            // Persist FAILED state in a dedicated transaction so failed uploads NEVER stay UPLOADING or become READY
            TransactionTemplate failTx = new TransactionTemplate(transactionManager);
            failTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            failTx.executeWithoutResult(status -> videoAssetRepository.findById(asset.getId()).ifPresent(fresh -> {
                if (fresh.getStatus() != VideoProcessingStatus.READY && fresh.getStatus() != VideoProcessingStatus.CANCELED) {
                    tenantDbSessionHelper.bindTransactionTenant(fresh.getTeacherId());
                    fresh.markFailed(ex.getMessage() != null ? ex.getMessage() : "Video container validation failed");
                    videoAssetRepository.saveAndFlush(fresh);
                }
            }));
            throw ex;
        }
    }

    public StreamSliceResponse resolveStreamSlice(
            String providerVideoId,
            String token,
            String expiresRaw,
            String country,
            String rangeHeader,
            boolean headOnly) {
        if (!localVideoBinaryGateway.verifyPlaybackToken(providerVideoId, token, expiresRaw, country, Instant.now())) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED, "Invalid, expired, or revoked video playback token");
        }

        TransactionTemplate readTx = new TransactionTemplate(transactionManager);
        readTx.setReadOnly(true);
        VideoAsset asset = readTx.execute(status -> videoAssetRepository.findByProviderVideoId(providerVideoId)
                .orElseThrow(() -> new BusinessException(ErrorCode.VIDEO_ASSET_NOT_FOUND, "Video asset not found")));

        if (asset.getStatus() != VideoProcessingStatus.READY) {
            throw new BusinessException(ErrorCode.VIDEO_PLAYBACK_NOT_READY, "Video asset is not READY for playback");
        }

        LocalVideoBinaryGateway.StoredLocalVideoSlice info = localVideoBinaryGateway.openStoredVideoInfo(providerVideoId);
        long total = info.totalSizeBytes();
        if (total <= 0) {
            throw new BusinessException(ErrorCode.VIDEO_ASSET_NOT_FOUND, "Stored video file is empty");
        }

        if (rangeHeader == null || rangeHeader.isBlank()) {
            // Full response if small (<= MAX_CHUNK_BYTES), otherwise initial bounded window
            if (total <= MAX_CHUNK_BYTES) {
                byte[] bytes = headOnly ? new byte[0] : localVideoBinaryGateway.readByteRange(providerVideoId, 0, (int) total);
                return new StreamSliceResponse(false, false, 0, total - 1, total, info.contentType(), bytes);
            }
            long end = MAX_CHUNK_BYTES - 1L;
            byte[] bytes = headOnly ? new byte[0] : localVideoBinaryGateway.readByteRange(providerVideoId, 0, MAX_CHUNK_BYTES);
            return new StreamSliceResponse(true, false, 0, end, total, info.contentType(), bytes);
        }

        String trimmed = rangeHeader.trim();
        if (!trimmed.startsWith("bytes=")) {
            return new StreamSliceResponse(false, true, 0, 0, total, info.contentType(), new byte[0]);
        }

        String spec = trimmed.substring("bytes=".length()).trim();
        int comma = spec.indexOf(',');
        if (comma > 0) {
            spec = spec.substring(0, comma).trim();
        }
        int dash = spec.indexOf('-');
        if (dash < 0) {
            return new StreamSliceResponse(false, true, 0, 0, total, info.contentType(), new byte[0]);
        }

        long start;
        long end;
        try {
            String left = spec.substring(0, dash).trim();
            String right = spec.substring(dash + 1).trim();
            if (left.isEmpty()) {
                // Suffix range: bytes=-500
                long suffixLen = Long.parseLong(right);
                if (suffixLen <= 0) {
                    return new StreamSliceResponse(false, true, 0, 0, total, info.contentType(), new byte[0]);
                }
                start = Math.max(0L, total - suffixLen);
                end = total - 1L;
            } else {
                start = Long.parseLong(left);
                end = right.isEmpty() ? (total - 1L) : Long.parseLong(right);
            }
        } catch (NumberFormatException ex) {
            return new StreamSliceResponse(false, true, 0, 0, total, info.contentType(), new byte[0]);
        }

        if (start < 0 || start >= total || end < start) {
            return new StreamSliceResponse(false, true, 0, 0, total, info.contentType(), new byte[0]);
        }

        long clampedEnd = Math.min(end, Math.min(total - 1L, start + MAX_CHUNK_BYTES - 1L));
        int len = (int) (clampedEnd - start + 1L);
        byte[] data = headOnly ? new byte[0] : localVideoBinaryGateway.readByteRange(providerVideoId, start, len);
        return new StreamSliceResponse(true, false, start, clampedEnd, total, info.contentType(), data);
    }

    public record StreamSliceResponse(
            boolean partialContent,
            boolean unsatisfiableRange,
            long startInclusive,
            long endInclusive,
            long totalSizeBytes,
            String contentType,
            byte[] data
    ) {
    }
}
