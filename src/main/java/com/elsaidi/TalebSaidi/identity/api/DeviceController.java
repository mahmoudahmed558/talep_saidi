package com.elsaidi.TalebSaidi.identity.api;

import com.elsaidi.TalebSaidi.common.api.ApiResponse;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.identity.application.DeviceManagementService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * REST endpoints for listing registered devices and resetting a student's bound device (ID-010, D-021).
 */
@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
@Tag(name = "Device & Session Management", description = "Device registration listing and administrative device reset")
public class DeviceController {

    private final DeviceManagementService deviceManagementService;

    @GetMapping("/devices")
    @Operation(summary = "List registered devices for the authenticated user")
    public ResponseEntity<ApiResponse<List<DeviceView>>> listOwnDevices(
            @AuthenticationPrincipal AuthenticatedUser principal) {
        List<DeviceView> devices = deviceManagementService.listUserDevices(principal.userId());
        return ResponseEntity.ok(ApiResponse.success("Devices retrieved successfully", devices));
    }

    @PostMapping("/users/{userId}/devices/reset")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'SUPPORT')")
    @Operation(summary = "Reset all registered devices and active sessions for a user (SUPER_ADMIN / SUPPORT only)")
    public ResponseEntity<ApiResponse<DeviceResetResponse>> resetUserDevices(
            @PathVariable UUID userId,
            @AuthenticationPrincipal AuthenticatedUser actor) {
        DeviceResetResponse result = deviceManagementService.resetDevices(userId, actor.userId());
        return ResponseEntity.ok(ApiResponse.success("User devices and active sessions reset successfully", result));
    }
}
