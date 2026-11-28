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

import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Orchestrates direct browser-to-provider video uploads, video metadata persistence,
 * tenant quota enforcement, and teacher space scoping (MED-003, PRD-005, D-005, ADR-006).
 *
 * <p><strong>Architectural Guarantee (DoD):</strong> Video file payloads never traverse the Spring Boot
 * application layer. The platform coordinates upload authorization, tracks metadata in {@code video_assets},
 * and verifies quota consumption prior to issuing tickets.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MediaUploadService {

    private final VideoProvider videoProvider;
    private final VideoAssetRepository videoAssetRepository;
    private final TeacherScope teacherScope;
    private final TeacherQuotaGuard teacherQuotaGuard;
    private final AuditTrailPublisher auditTrailPublisher;
    private final TenantDatabaseSessionHelper tenantDbSessionHelper;

    /**
     * Issues a direct-to-provider upload ticket after enforcing teacher tenant bounds,
     * {@link StaffPermission#VIDEO_UPLOAD} permissions, and server-side quota ceilings.
     */
    @Transactional
    public VideoUploadTicketView requestDirectUpload(CreateVideoUploadRequest request) {
        Objects.requireNonNull(request, "request must not be null");

        // 1. Resolve and verify effective teacher space context and RBAC permissions
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.VIDEO_UPLOAD);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        UUID actorUserId = teacherScope.currentAuthenticatedUser()
                .map(AuthenticatedUser::userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));

        // 2. Server-side quota guard (checks maxVideoAssets and duration ceiling under pessimistic lock)
        teacherQuotaGuard.assertCanUploadVideo(effectiveTeacherId, 0);

        // 3. Delegate to active video provider for presigned direct-upload ticket
        UUID internalAssetId = UUID.randomUUID();
        CreateUploadCommand command = new CreateUploadCommand(
                request.title(),
                internalAssetId,
                null,
                request.expectedSizeBytes()
        );
        UploadTicket ticket = videoProvider.createUpload(command);

        // 4. Persist pending video asset row in database
        VideoAsset asset = VideoAsset.createPendingUpload(
                internalAssetId,
                effectiveTeacherId,
                ticket.providerName(),
                ticket.providerVideoId(),
                request.title(),
                actorUserId
        );
        videoAssetRepository.save(asset);

        // 5. Emit security and lifecycle audit record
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
     * Lists video assets owned by the caller's effective teacher space with pagination.
     */
    @Transactional(readOnly = true)
    public Page<VideoAssetView> listTeacherVideos(Pageable pageable) {
        UUID effectiveTeacherId = teacherScope.requireEffectiveTeacherId();
        if (!teacherScope.canManageCurrentSpace(StaffPermission.VIDEO_UPLOAD.name())
                && !teacherScope.canManageCurrentSpace(StaffPermission.CONTENT_WRITE.name())) {
            throw new BusinessException(
                    ErrorCode.STAFF_PERMISSION_DENIED,
                    "Missing required permission: VIDEO_UPLOAD or CONTENT_WRITE"
            );
        }
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);
        return videoAssetRepository.findByTeacherIdOrderByCreatedAtDesc(effectiveTeacherId, pageable)
                .map(VideoAssetView::fromEntity);
    }

    /**
     * Retrieves a single video asset strictly scoped to the caller's teacher space.
     */
    @Transactional(readOnly = true)
    public VideoAssetView getTeacherVideo(UUID assetId) {
        Objects.requireNonNull(assetId, "assetId must not be null");
        UUID effectiveTeacherId = teacherScope.requireEffectiveTeacherId();
        if (!teacherScope.canManageCurrentSpace(StaffPermission.VIDEO_UPLOAD.name())
                && !teacherScope.canManageCurrentSpace(StaffPermission.CONTENT_WRITE.name())) {
            throw new BusinessException(
                    ErrorCode.STAFF_PERMISSION_DENIED,
                    "Missing required permission: VIDEO_UPLOAD or CONTENT_WRITE"
            );
        }
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        VideoAsset asset = videoAssetRepository.findByIdAndTeacherId(assetId, effectiveTeacherId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.VIDEO_ASSET_NOT_FOUND,
                        "Video asset not found or does not belong to your teacher space: " + assetId
                ));
        return VideoAssetView.fromEntity(asset);
    }
}
