package com.elsaidi.TalebSaidi.media.api;

import com.elsaidi.TalebSaidi.common.api.ApiResponse;
import com.elsaidi.TalebSaidi.media.application.MediaUploadService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Tenant-scoped video management API for teachers and assistants (MED-003, Wave 04 ISS-05B).
 */
@RestController
@RequestMapping("/api/v1/teacher/videos")
@RequiredArgsConstructor
@Tag(name = "Teacher Video Assets", description = "Direct upload tickets, retry/cancel, preview, and video asset management")
public class TeacherVideoUploadController {

    private final MediaUploadService mediaUploadService;

    @PostMapping(value = "/uploads", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canManageCurrentSpace('VIDEO_UPLOAD')")
    @Operation(summary = "Request a short-lived direct upload ticket for browser-to-provider upload")
    public ResponseEntity<ApiResponse<VideoUploadTicketView>> requestDirectUpload(
            @Valid @RequestBody CreateVideoUploadRequest request) {
        VideoUploadTicketView ticketView = mediaUploadService.requestDirectUpload(request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("Direct video upload ticket created successfully", ticketView));
    }

    @PostMapping("/{assetId}/retry-upload")
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canManageCurrentSpace('VIDEO_UPLOAD')")
    @Operation(summary = "Re-issue upload ticket for a FAILED, CANCELED, or stalled UPLOADING video asset without duplicating the asset")
    public ResponseEntity<ApiResponse<VideoUploadTicketView>> retryDirectUpload(
            @PathVariable UUID assetId,
            @RequestParam(value = "expectedSizeBytes", required = false) Long expectedSizeBytes) {
        VideoUploadTicketView ticket = mediaUploadService.retryDirectUpload(assetId, expectedSizeBytes);
        return ResponseEntity.ok(ApiResponse.success("Video upload retry ticket issued successfully", ticket));
    }

    @PostMapping("/{assetId}/cancel-upload")
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canManageCurrentSpace('VIDEO_UPLOAD')")
    @Operation(summary = "Cancel an in-flight video upload and clean partial storage")
    public ResponseEntity<ApiResponse<VideoAssetView>> cancelDirectUpload(@PathVariable UUID assetId) {
        VideoAssetView canceled = mediaUploadService.cancelDirectUpload(assetId);
        return ResponseEntity.ok(ApiResponse.success("Video upload canceled successfully", canceled));
    }

    @PostMapping("/{assetId}/preview-playback")
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and (@scope.canManageCurrentSpace('VIDEO_UPLOAD') or @scope.canManageCurrentSpace('CONTENT_WRITE'))")
    @Operation(summary = "Mint short-lived preview playback URL for a READY video asset in the teacher's library")
    public ResponseEntity<ApiResponse<TeacherVideoPreviewView>> previewVideo(@PathVariable UUID assetId) {
        TeacherVideoPreviewView preview = mediaUploadService.mintTeacherPreview(assetId);
        return ResponseEntity.ok(ApiResponse.success("Video preview playback authorized", preview));
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and (@scope.canManageCurrentSpace('VIDEO_UPLOAD') or @scope.canManageCurrentSpace('CONTENT_WRITE'))")
    @Operation(summary = "List video assets belonging to the authenticated teacher space")
    public ResponseEntity<ApiResponse<Page<VideoAssetView>>> listVideos(
            @PageableDefault(size = 20) Pageable pageable) {
        Page<VideoAssetView> page = mediaUploadService.listTeacherVideos(pageable);
        return ResponseEntity.ok(ApiResponse.success("Video assets retrieved successfully", page));
    }

    @GetMapping("/{assetId}")
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and (@scope.canManageCurrentSpace('VIDEO_UPLOAD') or @scope.canManageCurrentSpace('CONTENT_WRITE'))")
    @Operation(summary = "Get video asset details by ID within authenticated teacher space")
    public ResponseEntity<ApiResponse<VideoAssetView>> getVideo(
            @PathVariable UUID assetId) {
        VideoAssetView view = mediaUploadService.getTeacherVideo(assetId);
        return ResponseEntity.ok(ApiResponse.success("Video asset retrieved successfully", view));
    }
}
