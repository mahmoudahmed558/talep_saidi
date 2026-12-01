package com.elsaidi.TalebSaidi.media.application;

import com.elsaidi.TalebSaidi.common.audit.AuditTrailPublisher;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.common.security.StaffPermission;
import com.elsaidi.TalebSaidi.common.security.TeacherQuotaGuard;
import com.elsaidi.TalebSaidi.common.security.TeacherScope;
import com.elsaidi.TalebSaidi.common.security.TenantDatabaseSessionHelper;
import com.elsaidi.TalebSaidi.media.api.CreateVideoUploadRequest;
import com.elsaidi.TalebSaidi.media.api.TeacherVideoPreviewView;
import com.elsaidi.TalebSaidi.media.api.VideoAssetView;
import com.elsaidi.TalebSaidi.media.api.VideoUploadTicketView;
import com.elsaidi.TalebSaidi.media.domain.VideoAsset;
import com.elsaidi.TalebSaidi.media.infrastructure.persistence.VideoAssetRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Orchestrates direct browser-to-provider video uploads, retry/cancel lifecycle without row duplication,
 * teacher preview playback, video metadata persistence, tenant quota enforcement, and teacher space scoping
 * (MED-003, PRD-005, D-005, ADR-006, Wave 04 ISS-05B).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MediaUploadService {

    private final VideoProvider videoProvider;
    private final LocalVideoBinaryGateway localVideoBinaryGateway;
    private final VideoAssetRepository videoAssetRepository;
    private final TeacherScope teacherScope;
    private final TeacherQuotaGuard teacherQuotaGuard;
    private final AuditTrailPublisher auditTrailPublisher;
    private final TenantDatabaseSessionHelper tenantDbSessionHelper;

    @Transactional
    public VideoUploadTicketView requestDirectUpload(CreateVideoUploadRequest request) {
        Objects.requireNonNull(request, "request must not be null");

        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.VIDEO_UPLOAD);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        UUID actorUserId = teacherScope.currentAuthenticatedUser()
                .map(AuthenticatedUser::userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));

        teacherQuotaGuard.assertCanUploadVideo(effectiveTeacherId, 0);

        UUID internalAssetId = UUID.randomUUID();
        CreateUploadCommand command = new CreateUploadCommand(
                request.title(),
                internalAssetId,
                null,
                request.expectedSizeBytes()
        );
        UploadTicket ticket = videoProvider.createUpload(command);

        VideoAsset asset = VideoAsset.createPendingUpload(
                internalAssetId,
                effectiveTeacherId,
                ticket.providerName(),
                ticket.providerVideoId(),
                request.title(),
                actorUserId
        );
        videoAssetRepository.save(asset);

        auditTrailPublisher.publish(
                "VIDEO_UPLOAD_REQUESTED",
                "VIDEO_ASSET",
                asset.getId().toString(),
                Map.of(
                        "teacherId", effectiveTeacherId.toString(),
                        "provider", ticket.providerName(),
                        "providerVideoId", ticket.providerVideoId(),
                        "title", asset.getTitle() != null ? asset.getTitle() : ""
                )
        );

        log.info("Direct upload ticket issued: assetId={} providerVideoId={} provider={} teacherId={}",
                asset.getId(), ticket.providerVideoId(), ticket.providerName(), effectiveTeacherId);

        return new VideoUploadTicketView(
                asset.getId(),
                ticket.providerName(),
                ticket.providerVideoId(),
                ticket.uploadUrl(),
                ticket.protocol(),
                ticket.expiresAt(),
                ticket.uploadHeaders()
        );
    }

    /**
     * Re-issues an upload ticket on an existing {@code FAILED}, {@code CANCELED}, or stalled {@code UPLOADING}
     * {@link VideoAsset} without creating a duplicate row in {@code video_assets}.
     */
    @Transactional
    public VideoUploadTicketView retryDirectUpload(UUID assetId, Long expectedSizeBytes) {
        Objects.requireNonNull(assetId, "assetId must not be null");
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.VIDEO_UPLOAD);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        VideoAsset asset = videoAssetRepository.findByIdAndTeacherId(assetId, effectiveTeacherId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.VIDEO_ASSET_NOT_FOUND,
                        "Video asset not found or does not belong to your teacher space: " + assetId
                ));

        if (asset.getStatus() == VideoProcessingStatus.READY || asset.getStatus() == VideoProcessingStatus.ARCHIVED) {
            throw new BusinessException(
                    ErrorCode.CONCURRENCY_CONFLICT,
                    "Cannot retry upload for a video asset already in " + asset.getStatus() + " state"
            );
        }

        String oldProviderId = asset.getProviderVideoId();
        UploadTicket ticket = videoProvider.createUpload(new CreateUploadCommand(
                asset.getTitle() != null ? asset.getTitle() : "إعادة رفع فيديو",
                asset.getId(),
                null,
                expectedSizeBytes
        ));

        if ("local".equalsIgnoreCase(asset.getProvider()) && oldProviderId != null && oldProviderId.startsWith("loc-vid-")) {
            localVideoBinaryGateway.deleteStoredBinary(oldProviderId);
        }

        asset.resetForRetry(ticket.providerVideoId());
        videoAssetRepository.saveAndFlush(asset);

        auditTrailPublisher.publish(
                "VIDEO_UPLOAD_RETRIED",
                "VIDEO_ASSET",
                asset.getId().toString(),
                Map.of(
                        "teacherId", effectiveTeacherId.toString(),
                        "provider", ticket.providerName(),
                        "providerVideoId", ticket.providerVideoId()
                )
        );

        return new VideoUploadTicketView(
                asset.getId(),
                ticket.providerName(),
                ticket.providerVideoId(),
                ticket.uploadUrl(),
                ticket.protocol(),
                ticket.expiresAt(),
                ticket.uploadHeaders()
        );
    }

    /**
     * Cancels an in-flight {@code UPLOADING} video asset and cleans up any partial local binary.
     */
    @Transactional
    public VideoAssetView cancelDirectUpload(UUID assetId) {
        Objects.requireNonNull(assetId, "assetId must not be null");
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.VIDEO_UPLOAD);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        VideoAsset asset = videoAssetRepository.findByIdAndTeacherId(assetId, effectiveTeacherId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.VIDEO_ASSET_NOT_FOUND,
                        "Video asset not found or does not belong to your teacher space: " + assetId
                ));

        if (asset.getStatus() == VideoProcessingStatus.READY || asset.getStatus() == VideoProcessingStatus.ARCHIVED) {
            throw new BusinessException(
                    ErrorCode.CONCURRENCY_CONFLICT,
                    "Cannot cancel a video asset that is already " + asset.getStatus()
            );
        }

        if ("local".equalsIgnoreCase(asset.getProvider()) && asset.getProviderVideoId().startsWith("loc-vid-")) {
            localVideoBinaryGateway.deleteStoredBinary(asset.getProviderVideoId());
        }

        asset.markCanceled("تم إلغاء الرفع بواسطة المستخدم");
        VideoAsset saved = videoAssetRepository.saveAndFlush(asset);

        auditTrailPublisher.publish(
                "VIDEO_UPLOAD_CANCELED",
                "VIDEO_ASSET",
                saved.getId().toString(),
                Map.of("teacherId", effectiveTeacherId.toString(), "providerVideoId", saved.getProviderVideoId())
        );

        return VideoAssetView.fromEntity(saved);
    }

    /**
     * Mints a short-lived signed preview playback URL for a {@code READY} video inside the owning teacher's library.
     */
    @Transactional(readOnly = true)
    public TeacherVideoPreviewView mintTeacherPreview(UUID assetId) {
        Objects.requireNonNull(assetId, "assetId must not be null");
        UUID effectiveTeacherId = requireVideoLibraryReadAccess();
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        VideoAsset asset = videoAssetRepository.findByIdAndTeacherId(assetId, effectiveTeacherId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.VIDEO_ASSET_NOT_FOUND,
                        "Video asset not found or does not belong to your teacher space: " + assetId
                ));

        if (asset.getStatus() != VideoProcessingStatus.READY) {
            throw new BusinessException(ErrorCode.VIDEO_PLAYBACK_NOT_READY, "Video is not READY for preview yet");
        }

        String viewerRef = teacherScope.currentAuthenticatedUser()
                .map(u -> u.userId().toString())
                .orElse("staff-preview");

        PlaybackInfo playback = videoProvider.createPlayback(
                CreatePlaybackCommand.of(asset.getProviderVideoId(), Duration.ofMinutes(30), viewerRef)
        );

        return new TeacherVideoPreviewView(
                asset.getId(),
                playback.providerName(),
                playback.hlsUrl(),
                playback.expiresAt(),
                asset.getDurationSec()
        );
    }

    @Transactional(readOnly = true)
    public Page<VideoAssetView> listTeacherVideos(Pageable pageable) {
        UUID effectiveTeacherId = requireVideoLibraryReadAccess();
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);
        return videoAssetRepository.findByTeacherIdOrderByCreatedAtDesc(effectiveTeacherId, pageable)
                .map(VideoAssetView::fromEntity);
    }

    @Transactional(readOnly = true)
    public VideoAssetView getTeacherVideo(UUID assetId) {
        Objects.requireNonNull(assetId, "assetId must not be null");
        UUID effectiveTeacherId = requireVideoLibraryReadAccess();
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        VideoAsset asset = videoAssetRepository.findByIdAndTeacherId(assetId, effectiveTeacherId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.VIDEO_ASSET_NOT_FOUND,
                        "Video asset not found or does not belong to your teacher space: " + assetId
                ));
        return VideoAssetView.fromEntity(asset);
    }

    private UUID requireVideoLibraryReadAccess() {
        UUID effectiveTeacherId = teacherScope.requireEffectiveTeacherId();
        if (!teacherScope.canManageCurrentSpace(StaffPermission.VIDEO_UPLOAD.name())
                && !teacherScope.canManageCurrentSpace(StaffPermission.CONTENT_WRITE.name())) {
            throw new BusinessException(
                    ErrorCode.STAFF_PERMISSION_DENIED,
                    "Missing required permission: VIDEO_UPLOAD or CONTENT_WRITE"
            );
        }
        return effectiveTeacherId;
    }
}
