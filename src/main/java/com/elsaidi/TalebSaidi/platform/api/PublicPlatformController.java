package com.elsaidi.TalebSaidi.platform.api;

import com.elsaidi.TalebSaidi.common.api.ApiResponse;
import com.elsaidi.TalebSaidi.platform.api.AdminBroadcastDtos.PublicSystemBannerView;
import com.elsaidi.TalebSaidi.platform.application.AdminBroadcastService;
import com.elsaidi.TalebSaidi.platform.application.PlatformSettingsService;
import com.elsaidi.TalebSaidi.platform.domain.LookupCategory;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * Public discovery and configuration endpoints for client applications and guests (ADM-002, DoD).
 * Provides centralized lookup values (grades, subjects, governorates), public system configuration,
 * and active global system banners (Wave 07 — ISS-01).
 */
@RestController
@RequestMapping("/api/v1/public")
@RequiredArgsConstructor
@Tag(name = "Public Platform Settings & Lookups", description = "Public configuration and reference datasets")
public class PublicPlatformController {

    private final PlatformSettingsService settingsService;
    private final AdminBroadcastService broadcastService;

    @GetMapping("/banners")
    @Operation(summary = "Get active non-expired platform system banners")
    public ResponseEntity<ApiResponse<List<PublicSystemBannerView>>> getActiveBanners() {
        List<PublicSystemBannerView> banners = broadcastService.listActivePublicBanners();
        return ResponseEntity.ok(ApiResponse.success("Active system banners retrieved successfully", banners));
    }

    @GetMapping("/settings/config")
    @Operation(summary = "Get central public platform configuration and runtime policies (DoD)")
    public ResponseEntity<ApiResponse<PublicConfigView>> getPublicConfig() {
        PublicConfigView config = settingsService.getPublicConfig();
        return ResponseEntity.ok(ApiResponse.success("Platform public configuration retrieved successfully", config));
    }

    @GetMapping("/lookups")
    @Operation(summary = "Get all active platform lookup datasets grouped by category (grades, subjects, governorates)")
    public ResponseEntity<ApiResponse<Map<String, List<PlatformLookupView>>>> getAllLookups() {
        Map<String, List<PlatformLookupView>> lookups = settingsService.getAllActiveLookupsGrouped();
        return ResponseEntity.ok(ApiResponse.success("Platform lookups retrieved successfully", lookups));
    }

    @GetMapping("/lookups/{category}")
    @Operation(summary = "Get active platform lookups for a specific category (GRADE_LEVEL, SUBJECT, GOVERNORATE)")
    public ResponseEntity<ApiResponse<List<PlatformLookupView>>> getLookupsByCategory(
            @PathVariable LookupCategory category) {
        List<PlatformLookupView> lookups = settingsService.getLookups(category, true);
        return ResponseEntity.ok(ApiResponse.success("Category lookups retrieved successfully", lookups));
    }
}
