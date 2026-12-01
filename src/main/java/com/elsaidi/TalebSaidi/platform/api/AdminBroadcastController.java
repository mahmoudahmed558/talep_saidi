package com.elsaidi.TalebSaidi.platform.api;

import com.elsaidi.TalebSaidi.common.api.ApiResponse;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.platform.api.AdminBroadcastDtos.AdminBroadcastView;
import com.elsaidi.TalebSaidi.platform.api.AdminBroadcastDtos.BroadcastPreviewRequest;
import com.elsaidi.TalebSaidi.platform.api.AdminBroadcastDtos.BroadcastPreviewView;
import com.elsaidi.TalebSaidi.platform.api.AdminBroadcastDtos.BroadcastReasonRequest;
import com.elsaidi.TalebSaidi.platform.api.AdminBroadcastDtos.CreateBroadcastRequest;
import com.elsaidi.TalebSaidi.platform.application.AdminBroadcastService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Super Admin Broadcast & System Banner Control Plane (Wave 07 — ISS-01).
 */
@RestController
@RequestMapping("/api/v1/admin/broadcasts")
@RequiredArgsConstructor
@PreAuthorize("hasRole('SUPER_ADMIN')")
@Tag(name = "Admin Broadcasts & System Banners", description = "Targeted platform announcements and banners")
public class AdminBroadcastController {

    private final AdminBroadcastService broadcastService;

    @PostMapping("/preview")
    @Operation(summary = "Preview eligible recipient count for a target audience before sending")
    public ResponseEntity<ApiResponse<BroadcastPreviewView>> previewAudience(
            @Valid @RequestBody BroadcastPreviewRequest request) {
        BroadcastPreviewView view = broadcastService.previewAudience(request);
        return ResponseEntity.ok(ApiResponse.success("Broadcast audience preview computed", view));
    }

    @PostMapping
    @Operation(summary = "Create and queue/schedule an idempotent broadcast campaign (non-blocking async delivery)")
    public ResponseEntity<ApiResponse<AdminBroadcastView>> createBroadcast(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateBroadcastRequest request,
            @AuthenticationPrincipal AuthenticatedUser actor) {
        AdminBroadcastView view = broadcastService.createBroadcast(request, idempotencyKey, actor.userId());
        HttpStatus status = view.idempotentReplay() ? HttpStatus.OK : HttpStatus.ACCEPTED;
        String message = view.idempotentReplay()
                ? "Broadcast already created for this Idempotency-Key (idempotent replay)"
                : "Broadcast queued for background delivery";
        return ResponseEntity.status(status).body(ApiResponse.success(message, view));
    }

    @GetMapping
    @Operation(summary = "List broadcast campaigns with delivery counters")
    public ResponseEntity<ApiResponse<Page<AdminBroadcastView>>> listBroadcasts(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(ApiResponse.success(
                "Broadcast campaigns retrieved",
                broadcastService.listBroadcasts(page, size)
        ));
    }

    @GetMapping("/{broadcastId}")
    @Operation(summary = "Get a single broadcast campaign status and delivery metrics")
    public ResponseEntity<ApiResponse<AdminBroadcastView>> getBroadcast(@PathVariable UUID broadcastId) {
        return ResponseEntity.ok(ApiResponse.success(
                "Broadcast campaign retrieved",
                broadcastService.getBroadcast(broadcastId)
        ));
    }

    @PostMapping("/{broadcastId}/cancel")
    @Operation(summary = "Cancel an active or scheduled broadcast and immediately take down its system banner")
    public ResponseEntity<ApiResponse<AdminBroadcastView>> cancelBroadcast(
            @PathVariable UUID broadcastId,
            @Valid @RequestBody BroadcastReasonRequest request,
            @AuthenticationPrincipal AuthenticatedUser actor) {
        AdminBroadcastView view = broadcastService.cancelBroadcast(broadcastId, request.reason(), actor.userId());
        return ResponseEntity.ok(ApiResponse.success("Broadcast cancelled", view));
    }

    @PostMapping("/{broadcastId}/retry")
    @Operation(summary = "Retry delivery for failed or undelivered recipients (exact-once ledger safe)")
    public ResponseEntity<ApiResponse<AdminBroadcastView>> retryBroadcast(
            @PathVariable UUID broadcastId,
            @Valid @RequestBody BroadcastReasonRequest request,
            @AuthenticationPrincipal AuthenticatedUser actor) {
        AdminBroadcastView view = broadcastService.retryBroadcast(broadcastId, request.reason(), actor.userId());
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(ApiResponse.success("Broadcast retry queued", view));
    }
}
