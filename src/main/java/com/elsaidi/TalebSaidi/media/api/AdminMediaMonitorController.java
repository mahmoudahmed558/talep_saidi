package com.elsaidi.TalebSaidi.media.api;

import com.elsaidi.TalebSaidi.common.api.ApiResponse;
import com.elsaidi.TalebSaidi.common.api.PageResponse;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.common.security.rbac.SuperAdminOnly;
import com.elsaidi.TalebSaidi.media.application.AdminMediaMonitorService;
import com.elsaidi.TalebSaidi.media.application.VideoProcessingStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Super Admin Media Pipeline Monitor & Provider Reconciliation API (Wave 07 — ISS-01).
 */
@RestController
@RequestMapping("/api/v1/admin/media")
@RequiredArgsConstructor
@SuperAdminOnly
@Tag(name = "Admin Media Monitor", description = "Global video pipeline status monitoring and guarded provider reconciliation")
public class AdminMediaMonitorController {

    private final AdminMediaMonitorService mediaMonitorService;

    @GetMapping("/summary")
    @Operation(summary = "Get global counts of video assets by processing status and stale pending jobs")
    public ResponseEntity<ApiResponse<AdminMediaMonitorService.MediaMonitorSummary>> getSummary() {
        return ResponseEntity.ok(ApiResponse.success("Media monitor summary retrieved", mediaMonitorService.getSummary()));
    }

    @GetMapping("/videos")
    @Operation(summary = "List and filter global video assets across all teacher spaces with age & failure diagnostics")
    public ResponseEntity<ApiResponse<PageResponse<AdminMediaAssetView>>> listVideos(
            @RequestParam(name = "status", required = false) VideoProcessingStatus status,
            @RequestParam(name = "teacherId", required = false) UUID teacherId,
            @RequestParam(name = "staleOnly", defaultValue = "false") boolean staleOnly,
            @RequestParam(name = "q", required = false) String query,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {
        PageResponse<AdminMediaAssetView> result = mediaMonitorService.listVideoAssets(status, teacherId, staleOnly, query, page, size);
        return ResponseEntity.ok(ApiResponse.success("Media assets retrieved successfully", result));
    }

    @PostMapping("/videos/{assetId}/reconcile")
    @Operation(summary = "Trigger legitimate provider status reconciliation for a pending video asset (never forges READY)")
    public ResponseEntity<ApiResponse<AdminMediaAssetView>> reconcileVideo(
            @PathVariable UUID assetId,
            @Valid @RequestBody AdminMediaReasonRequest request,
            @AuthenticationPrincipal AuthenticatedUser actor) {
        AdminMediaAssetView updated = mediaMonitorService.reconcileVideoAsset(assetId, request.reason(), actor);
        return ResponseEntity.ok(ApiResponse.success("Media asset reconciliation completed", updated));
    }
}
