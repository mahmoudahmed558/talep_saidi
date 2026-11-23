package com.elsaidi.TalebSaidi.platform.api;

import com.elsaidi.TalebSaidi.common.api.ApiResponse;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.common.security.rbac.SuperAdminOnly;
import com.elsaidi.TalebSaidi.platform.application.PlatformSettingsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Super-Admin endpoints for managing global platform settings and retention policies (ADM-002).
 */
@RestController
@RequestMapping("/api/v1/admin/settings")
@RequiredArgsConstructor
@SuperAdminOnly
@Tag(name = "Admin Platform Settings", description = "Global platform configuration and retention policies")
public class AdminPlatformSettingsController {

    private final PlatformSettingsService settingsService;

    @GetMapping
    @Operation(summary = "List all global platform settings and retention policies")
    public ResponseEntity<ApiResponse<List<PlatformSettingView>>> getAllSettings() {
        List<PlatformSettingView> settings = settingsService.getAllSettings();
        return ResponseEntity.ok(ApiResponse.success("Platform settings retrieved successfully", settings));
    }

    @GetMapping("/{key}")
    @Operation(summary = "Get specific platform setting details by key")
    public ResponseEntity<ApiResponse<PlatformSettingView>> getSetting(@PathVariable String key) {
        PlatformSettingView setting = settingsService.getSetting(key);
        return ResponseEntity.ok(ApiResponse.success("Platform setting retrieved successfully", setting));
    }

    @PutMapping("/{key}")
    @Operation(summary = "Update platform setting with optimistic locking, cache invalidation, and audit logging")
    public ResponseEntity<ApiResponse<PlatformSettingView>> updateSetting(
            @PathVariable String key,
            @Valid @RequestBody UpdateSettingRequest request,
            @AuthenticationPrincipal AuthenticatedUser actor) {
        PlatformSettingView updated = settingsService.updateSetting(key, request, actor);
        return ResponseEntity.ok(ApiResponse.success("Platform setting updated successfully", updated));
    }
}
