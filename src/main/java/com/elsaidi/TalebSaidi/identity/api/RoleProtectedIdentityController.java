package com.elsaidi.TalebSaidi.identity.api;

import com.elsaidi.TalebSaidi.common.api.ApiResponse;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.common.security.rbac.StudentOnly;
import com.elsaidi.TalebSaidi.common.security.rbac.SuperAdminOnly;
import com.elsaidi.TalebSaidi.common.security.rbac.SupportOrSuperAdmin;
import com.elsaidi.TalebSaidi.common.security.rbac.TeacherOnly;
import com.elsaidi.TalebSaidi.common.security.rbac.TeacherOrModerator;
import com.elsaidi.TalebSaidi.identity.application.DeviceManagementService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Role-segmented identity endpoints enforcing defense-in-depth RBAC (HTTP matchers + {@code @PreAuthorize}
 * meta-annotations) across all 5 active MVP platform roles, strictly separating {@code SUPER_ADMIN}
 * from {@code SUPPORT} and {@code TEACHER} from {@code MODERATOR} (ID-011).
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
@Tag(name = "Identity RBAC", description = "Role-protected identity and account administration endpoints")
public class RoleProtectedIdentityController {

    private final UserLifecycleService userLifecycleService;
    private final DeviceManagementService deviceManagementService;

    @GetMapping("/auth/me")
    @Operation(summary = "Retrieve authenticated user's own account view")
    public ResponseEntity<ApiResponse<UserAccountView>> currentUser(
            @AuthenticationPrincipal AuthenticatedUser principal) {
        return ResponseEntity.ok(ApiResponse.success(userLifecycleService.getById(principal.userId())));
    }

    @PostMapping(value = "/account/avatar", consumes = org.springframework.http.MediaType.MULTIPART_FORM_DATA_VALUE)
    @org.springframework.security.access.prepost.PreAuthorize("hasAnyRole('STUDENT','TEACHER','MODERATOR','SUPPORT')")
    @Operation(summary = "Upload and sanitize own profile avatar (STUDENT, TEACHER, MODERATOR, SUPPORT only; SUPER_ADMIN forbidden)")
    public ResponseEntity<ApiResponse<UserAccountView>> uploadOwnAvatar(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @org.springframework.web.bind.annotation.RequestPart("file") org.springframework.web.multipart.MultipartFile file)
            throws java.io.IOException {
        UserAccountView updated = userLifecycleService.uploadOwnAvatar(
                principal.userId(),
                file != null ? file.getBytes() : new byte[0],
                file != null ? file.getContentType() : null
        );
        return ResponseEntity.ok(ApiResponse.success("Profile avatar updated successfully", updated));
    }

    @org.springframework.web.bind.annotation.DeleteMapping("/account/avatar")
    @org.springframework.security.access.prepost.PreAuthorize("hasAnyRole('STUDENT','TEACHER','MODERATOR','SUPPORT')")
    @Operation(summary = "Remove own profile avatar (STUDENT, TEACHER, MODERATOR, SUPPORT only; SUPER_ADMIN forbidden)")
    public ResponseEntity<ApiResponse<UserAccountView>> removeOwnAvatar(
            @AuthenticationPrincipal AuthenticatedUser principal) {
        UserAccountView updated = userLifecycleService.removeOwnAvatar(principal.userId());
        return ResponseEntity.ok(ApiResponse.success("Profile avatar removed successfully", updated));
    }

    @PostMapping("/admin/users/{userId}/suspend")
    @SuperAdminOnly
    @Operation(summary = "Suspend a platform account (SUPER_ADMIN only; SUPPORT strictly forbidden)")
    public ResponseEntity<ApiResponse<UserAccountView>> suspendUser(@PathVariable UUID userId) {
        return ResponseEntity.ok(ApiResponse.success(
                "Account suspended successfully",
                userLifecycleService.suspendAccount(userId)));
    }

    @PostMapping("/admin/users/{userId}/reactivate")
    @SuperAdminOnly
    @Operation(summary = "Reactivate a suspended platform account (SUPER_ADMIN only)")
    public ResponseEntity<ApiResponse<UserAccountView>> reactivateUser(@PathVariable UUID userId) {
        return ResponseEntity.ok(ApiResponse.success(
                "Account reactivated successfully",
                userLifecycleService.reactivateAccount(userId)));
    }

    @GetMapping("/support/users/{userId}")
    @SupportOrSuperAdmin
    @Operation(summary = "Inspect user account details for support triage (SUPER_ADMIN & SUPPORT)")
    public ResponseEntity<ApiResponse<UserAccountView>> inspectUserForSupport(@PathVariable UUID userId) {
        return ResponseEntity.ok(ApiResponse.success(userLifecycleService.getById(userId)));
    }

    @PostMapping("/support/users/{userId}/devices/reset")
    @SupportOrSuperAdmin
    @Operation(summary = "Reset registered devices for a user (SUPER_ADMIN & SUPPORT)")
    public ResponseEntity<ApiResponse<DeviceResetResponse>> resetDevicesViaSupport(
            @PathVariable UUID userId,
            @AuthenticationPrincipal AuthenticatedUser actor) {
        return ResponseEntity.ok(ApiResponse.success(
                "User devices reset successfully",
                deviceManagementService.resetDevices(userId, actor.userId())));
    }

    @GetMapping("/teacher/me")
    @TeacherOrModerator
    @Operation(summary = "Teacher space identity context (TEACHER & MODERATOR)")
    public ResponseEntity<ApiResponse<UserAccountView>> teacherWorkspaceIdentity(
            @AuthenticationPrincipal AuthenticatedUser principal) {
        return ResponseEntity.ok(ApiResponse.success(userLifecycleService.getById(principal.userId())));
    }

    @GetMapping("/teacher/owner-profile")
    @TeacherOnly
    @Operation(summary = "Teacher owner-only settings profile (TEACHER only; MODERATOR strictly forbidden)")
    public ResponseEntity<ApiResponse<UserAccountView>> teacherOwnerProfile(
            @AuthenticationPrincipal AuthenticatedUser principal) {
        return ResponseEntity.ok(ApiResponse.success(userLifecycleService.getById(principal.userId())));
    }

    @GetMapping("/student/profile/me")
    @StudentOnly
    @Operation(summary = "Student academic profile (STUDENT only)")
    public ResponseEntity<ApiResponse<UserAccountView>> studentProfile(
            @AuthenticationPrincipal AuthenticatedUser principal) {
        return ResponseEntity.ok(ApiResponse.success(userLifecycleService.getById(principal.userId())));
    }
}
