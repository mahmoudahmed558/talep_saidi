package com.elsaidi.TalebSaidi.platform.api;

import com.elsaidi.TalebSaidi.common.api.ApiResponse;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.common.security.rbac.SuperAdminOnly;
import com.elsaidi.TalebSaidi.platform.application.PlatformSettingsService;
import com.elsaidi.TalebSaidi.platform.domain.LookupCategory;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Super-Admin CRUD endpoints for platform reference lookup tables (grades, subjects, governorates) (ADM-002).
 */
@RestController
@RequestMapping("/api/v1/admin/lookups")
@RequiredArgsConstructor
@SuperAdminOnly
@Tag(name = "Admin Platform Lookups", description = "Central reference lookup datasets management")
public class AdminPlatformLookupsController {

    private final PlatformSettingsService settingsService;

    @GetMapping
    @Operation(summary = "List all platform lookup records with optional category filter")
    public ResponseEntity<ApiResponse<List<PlatformLookupView>>> listLookups(
            @RequestParam(required = false) LookupCategory category) {
        List<PlatformLookupView> lookups = settingsService.getAllLookupsForAdmin(category);
        return ResponseEntity.ok(ApiResponse.success("Platform lookups retrieved successfully", lookups));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get specific lookup details by ID")
    public ResponseEntity<ApiResponse<PlatformLookupView>> getLookupById(@PathVariable Long id) {
        PlatformLookupView lookup = settingsService.getLookupById(id);
        return ResponseEntity.ok(ApiResponse.success("Platform lookup retrieved successfully", lookup));
    }

    @PostMapping
    @Operation(summary = "Create a new platform lookup record with audit logging and cache invalidation")
    public ResponseEntity<ApiResponse<PlatformLookupView>> createLookup(
            @Valid @RequestBody CreateLookupRequest request,
            @AuthenticationPrincipal AuthenticatedUser actor) {
        PlatformLookupView created = settingsService.createLookup(request, actor);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("Platform lookup created successfully", created));
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update an existing platform lookup record with audit logging and cache invalidation")
    public ResponseEntity<ApiResponse<PlatformLookupView>> updateLookup(
            @PathVariable Long id,
            @Valid @RequestBody UpdateLookupRequest request,
            @AuthenticationPrincipal AuthenticatedUser actor) {
        PlatformLookupView updated = settingsService.updateLookup(id, request, actor);
        return ResponseEntity.ok(ApiResponse.success("Platform lookup updated successfully", updated));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Delete a platform lookup record with audit logging and cache invalidation")
    public ResponseEntity<ApiResponse<Void>> deleteLookup(
            @PathVariable Long id,
            @AuthenticationPrincipal AuthenticatedUser actor) {
        settingsService.deleteLookup(id, actor);
        return ResponseEntity.ok(ApiResponse.success("Platform lookup deleted successfully", null));
    }
}
