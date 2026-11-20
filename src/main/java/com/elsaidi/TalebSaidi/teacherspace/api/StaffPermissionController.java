package com.elsaidi.TalebSaidi.teacherspace.api;

import com.elsaidi.TalebSaidi.common.api.ApiResponse;
import com.elsaidi.TalebSaidi.common.security.PermissionBundle;
import com.elsaidi.TalebSaidi.common.security.TeacherScope;
import com.elsaidi.TalebSaidi.common.security.rbac.TeacherOnly;
import com.elsaidi.TalebSaidi.teacherspace.application.StaffPermissionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * REST endpoints for managing granular assistant permissions and ready-made bundles (TEN-003).
 * Restricted strictly to {@code TEACHER} owners, always resolving {@code effectiveTeacherId}
 * from server-side {@link TeacherScope}.
 */
@RestController
@RequestMapping("/api/v1/teacher/staff")
@RequiredArgsConstructor
@TeacherOnly
@Tag(name = "Staff Permission Catalog", description = "Granular assistant permissions (7 keys) and optional bundles")
public class StaffPermissionController {

    private final StaffPermissionService staffPermissionService;
    private final TeacherScope teacherScope;

    @GetMapping("/permissions/catalog")
    @Operation(summary = "Retrieve the canonical 7 assistant permissions and 4 optional bundles")
    public ResponseEntity<ApiResponse<PermissionCatalogResponse>> getCatalog() {
        teacherScope.requireEffectiveTeacherId();
        return ResponseEntity.ok(ApiResponse.success(
                "Permission catalog retrieved successfully",
                staffPermissionService.getCatalog()));
    }

    @GetMapping("/{staffUserId}/permissions")
    @Operation(summary = "Retrieve currently granted permissions for an assistant in the teacher's space")
    public ResponseEntity<ApiResponse<StaffPermissionsView>> getStaffPermissions(
            @PathVariable UUID staffUserId) {
        UUID effectiveTeacherId = teacherScope.requireEffectiveTeacherId();
        StaffPermissionsView view = staffPermissionService.getStaffPermissions(effectiveTeacherId, staffUserId);
        return ResponseEntity.ok(ApiResponse.success("Staff permissions retrieved successfully", view));
    }

    @PostMapping("/{staffUserId}/permissions/grant")
    @Operation(summary = "Grant one or more individual permissions to an assistant (idempotent)")
    public ResponseEntity<ApiResponse<StaffPermissionsView>> grantPermissions(
            @PathVariable UUID staffUserId,
            @Valid @RequestBody ModifyStaffPermissionsRequest request) {
        UUID effectiveTeacherId = teacherScope.requireEffectiveTeacherId();
        StaffPermissionsView view = staffPermissionService.grantPermissions(
                effectiveTeacherId, staffUserId, request.permissions());
        return ResponseEntity.ok(ApiResponse.success("Permissions granted successfully", view));
    }

    @PostMapping("/{staffUserId}/permissions/revoke")
    @Operation(summary = "Revoke one or more individual permissions from an assistant (immediate effect)")
    public ResponseEntity<ApiResponse<StaffPermissionsView>> revokePermissions(
            @PathVariable UUID staffUserId,
            @Valid @RequestBody ModifyStaffPermissionsRequest request) {
        UUID effectiveTeacherId = teacherScope.requireEffectiveTeacherId();
        StaffPermissionsView view = staffPermissionService.revokePermissions(
                effectiveTeacherId, staffUserId, request.permissions());
        return ResponseEntity.ok(ApiResponse.success("Permissions revoked successfully", view));
    }

    @PutMapping("/{staffUserId}/permissions")
    @Operation(summary = "Replace an assistant's entire permission set atomically")
    public ResponseEntity<ApiResponse<StaffPermissionsView>> replacePermissions(
            @PathVariable UUID staffUserId,
            @Valid @RequestBody ReplaceStaffPermissionsRequest request) {
        UUID effectiveTeacherId = teacherScope.requireEffectiveTeacherId();
        StaffPermissionsView view = staffPermissionService.replacePermissions(
                effectiveTeacherId, staffUserId, request.permissions());
        return ResponseEntity.ok(ApiResponse.success("Permissions updated successfully", view));
    }

    @PutMapping("/{staffUserId}/permissions/bundle/{bundle}")
    @Operation(summary = "Apply a ready-made permission bundle (CONTENT, EXAM, GRADING, FULL)")
    public ResponseEntity<ApiResponse<StaffPermissionsView>> applyBundle(
            @PathVariable UUID staffUserId,
            @PathVariable PermissionBundle bundle,
            @RequestParam(name = "merge", defaultValue = "false") boolean merge) {
        UUID effectiveTeacherId = teacherScope.requireEffectiveTeacherId();
        StaffPermissionsView view = staffPermissionService.applyBundle(
                effectiveTeacherId, staffUserId, bundle, merge);
        return ResponseEntity.ok(ApiResponse.success("Permission bundle applied successfully", view));
    }
}
