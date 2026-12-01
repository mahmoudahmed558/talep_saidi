package com.elsaidi.TalebSaidi.identity.api;

import com.elsaidi.TalebSaidi.common.api.ApiResponse;
import com.elsaidi.TalebSaidi.common.api.PageResponse;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.common.security.rbac.SuperAdminOnly;
import com.elsaidi.TalebSaidi.identity.application.AdminUserGovernanceService;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.identity.domain.UserStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Super Admin User Governance API covering all roles, privileged account onboarding,
 * suspension/activation with mandatory audit reason, and last-SUPER_ADMIN protection (Wave 07 — ISS-01).
 */
@RestController
@RequestMapping("/api/v1/admin/users")
@RequiredArgsConstructor
@SuperAdminOnly
@Tag(name = "Admin User Governance", description = "Platform-wide user search, lifecycle governance, and guarded privileged provisioning")
public class AdminUserGovernanceController {

    private final AdminUserGovernanceService governanceService;

    @GetMapping
    @Operation(summary = "Search and filter platform users across all roles with masked PII")
    public ResponseEntity<ApiResponse<PageResponse<AdminUserGovernanceView>>> listUsers(
            @RequestParam(name = "role", required = false) UserRole role,
            @RequestParam(name = "status", required = false) UserStatus status,
            @RequestParam(name = "q", required = false) String query,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {
        Page<AdminUserGovernanceView> result = governanceService.searchUsers(role, status, query, page, size);
        return ResponseEntity.ok(ApiResponse.success("Users retrieved successfully", PageResponse.of(result)));
    }

    @PostMapping("/privileged")
    @Operation(summary = "Create a new SUPPORT or SUPER_ADMIN account with elevated confirmation and audit trail")
    public ResponseEntity<ApiResponse<AdminUserGovernanceView>> createPrivilegedUser(
            @Valid @RequestBody CreatePrivilegedUserRequest request,
            @AuthenticationPrincipal AuthenticatedUser actor) {
        AdminUserGovernanceView created = governanceService.createPrivilegedUser(request, actor);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("Privileged user created successfully", created));
    }

    @PatchMapping("/{userId}/suspend")
    @Operation(summary = "Suspend a user account with mandatory reason (protects the last active SUPER_ADMIN)")
    public ResponseEntity<ApiResponse<AdminUserGovernanceView>> suspendUser(
            @PathVariable UUID userId,
            @Valid @RequestBody AdminReasonRequest request,
            @AuthenticationPrincipal AuthenticatedUser actor) {
        AdminUserGovernanceView updated = governanceService.suspendUser(userId, request.reason(), actor);
        return ResponseEntity.ok(ApiResponse.success("User suspended successfully", updated));
    }

    @PatchMapping("/{userId}/activate")
    @Operation(summary = "Activate or reactivate a user account with mandatory reason")
    public ResponseEntity<ApiResponse<AdminUserGovernanceView>> activateUser(
            @PathVariable UUID userId,
            @Valid @RequestBody AdminReasonRequest request,
            @AuthenticationPrincipal AuthenticatedUser actor) {
        AdminUserGovernanceView updated = governanceService.activateUser(userId, request.reason(), actor);
        return ResponseEntity.ok(ApiResponse.success("User activated successfully", updated));
    }

    @PatchMapping("/{userId}/unlock")
    @Operation(summary = "Unlock a login-locked user account with mandatory reason")
    public ResponseEntity<ApiResponse<AdminUserGovernanceView>> unlockUser(
            @PathVariable UUID userId,
            @Valid @RequestBody AdminReasonRequest request,
            @AuthenticationPrincipal AuthenticatedUser actor) {
        AdminUserGovernanceView updated = governanceService.unlockUser(userId, request.reason(), actor);
        return ResponseEntity.ok(ApiResponse.success("User unlocked successfully", updated));
    }
}
