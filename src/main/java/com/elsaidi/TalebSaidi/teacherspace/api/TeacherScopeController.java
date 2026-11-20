package com.elsaidi.TalebSaidi.teacherspace.api;

import com.elsaidi.TalebSaidi.common.api.ApiResponse;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.common.security.PlatformRoles;
import com.elsaidi.TalebSaidi.common.security.StaffPermission;
import com.elsaidi.TalebSaidi.common.security.TeacherScope;
import com.elsaidi.TalebSaidi.common.security.rbac.TeacherOrModerator;
import com.elsaidi.TalebSaidi.teacherspace.application.TeacherSpaceService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Tenant-scoped endpoints exposing server-resolved effective teacher context and demonstrating
 * 3-layer {@code @PreAuthorize("@scope.canManage(...)")} & {@code @scope.canAccessSpace(...)}
 * enforcement for both {@code TEACHER} and {@code MODERATOR} principals (TEN-003, TEN-004).
 */
@RestController
@RequestMapping("/api/v1/teacher")
@RequiredArgsConstructor
@Tag(name = "Teacher Scope & Authorization", description = "Server-resolved tenant scope and granular permission verification")
public class TeacherScopeController {

    private final TeacherScope teacherScope;
    private final TeacherSpaceService teacherSpaceService;

    @GetMapping("/scope")
    @TeacherOrModerator
    @Operation(summary = "Resolve the caller's active effective teacher space and live permissions from server context")
    public ResponseEntity<ApiResponse<TeacherScopeView>> getCurrentScope(
            @AuthenticationPrincipal AuthenticatedUser principal) {
        UUID effectiveTeacherId = teacherScope.requireEffectiveTeacherId();
        Set<StaffPermission> permissions = teacherScope.getEffectivePermissions();
        boolean isOwner = PlatformRoles.TEACHER.equals(principal.role())
                && principal.userId().equals(effectiveTeacherId);
        TeacherScopeView view = new TeacherScopeView(
                effectiveTeacherId,
                principal.userId(),
                principal.role(),
                isOwner,
                permissions
        );
        return ResponseEntity.ok(ApiResponse.success("Tenant scope resolved successfully", view));
    }

    @GetMapping("/spaces/{teacherId}/profile")
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canAccessSpace(#teacherId)")
    @Operation(summary = "Access a teacher space profile strictly guarded by @scope.canAccessSpace(#teacherId)")
    public ResponseEntity<ApiResponse<TeacherProfileView>> getScopedSpaceProfile(
            @PathVariable UUID teacherId) {
        // Defense-in-depth: also assert server-side tenant match inside handler
        teacherScope.assertRequestTeacherIdMatches(teacherId);
        TeacherProfileView view = teacherSpaceService.getTeacherProfile(teacherId);
        return ResponseEntity.ok(ApiResponse.success("Scoped teacher profile retrieved successfully", view));
    }

    @GetMapping("/spaces/{teacherId}/access-check/{permission}")
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canManage(#teacherId, #permission)")
    @Operation(summary = "Verify 3-layer RBAC + TenantScope + live StaffPermission enforcement via @scope.canManage")
    public ResponseEntity<ApiResponse<Map<String, Object>>> checkPermissionAccess(
            @PathVariable UUID teacherId,
            @PathVariable String permission) {
        StaffPermission validated = StaffPermission.fromKey(permission);
        teacherScope.requirePermission(teacherId, validated);
        return ResponseEntity.ok(ApiResponse.success(
                "Permission verified",
                Map.of(
                        "teacherId", teacherId.toString(),
                        "permission", validated.name(),
                        "allowed", true
                )));
    }
}
