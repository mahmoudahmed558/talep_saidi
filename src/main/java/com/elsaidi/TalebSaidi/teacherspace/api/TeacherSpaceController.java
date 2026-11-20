package com.elsaidi.TalebSaidi.teacherspace.api;

import com.elsaidi.TalebSaidi.common.api.ApiResponse;
import com.elsaidi.TalebSaidi.common.security.TeacherScope;
import com.elsaidi.TalebSaidi.common.security.rbac.TeacherOnly;
import com.elsaidi.TalebSaidi.teacherspace.application.TeacherQuotaService;
import com.elsaidi.TalebSaidi.teacherspace.application.TeacherSpaceService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Controller for teacher-owned space operations: profile updates (TEN-001)
 * and assistant membership management (TEN-002).
 * Restricted strictly to authenticated active {@code TEACHER} accounts via {@link TeacherScope} (TEN-004).
 */
@RestController
@RequestMapping("/api/v1/teacher")
@RequiredArgsConstructor
@TeacherOnly
@Tag(name = "Teacher Space Self-Management", description = "Teacher profile customization and assistant staff management")
public class TeacherSpaceController {

    private final TeacherSpaceService teacherSpaceService;
    private final TeacherQuotaService teacherQuotaService;
    private final TeacherScope teacherScope;

    @GetMapping("/profile")
    @Operation(summary = "Get current authenticated teacher's profile")
    public ResponseEntity<ApiResponse<TeacherProfileView>> getMyProfile() {
        UUID effectiveTeacherId = teacherScope.requireEffectiveTeacherId();
        TeacherProfileView view = teacherSpaceService.getTeacherProfile(effectiveTeacherId);
        return ResponseEntity.ok(ApiResponse.success("Teacher profile retrieved successfully", view));
    }

    @GetMapping("/quotas")
    @Operation(summary = "Get current capacity quotas and live usage (students, staff, video) for this space")
    public ResponseEntity<ApiResponse<TeacherQuotaUsageView>> getMyQuotaUsage() {
        UUID effectiveTeacherId = teacherScope.requireEffectiveTeacherId();
        TeacherQuotaUsageView usage = teacherQuotaService.getQuotaUsage(effectiveTeacherId);
        return ResponseEntity.ok(ApiResponse.success("Teacher quota usage retrieved successfully", usage));
    }

    @PutMapping("/profile")
    @Operation(summary = "Update current authenticated teacher's profile details")
    public ResponseEntity<ApiResponse<TeacherProfileView>> updateMyProfile(
            @Valid @RequestBody UpdateTeacherProfileRequest request) {
        UUID effectiveTeacherId = teacherScope.requireEffectiveTeacherId();
        TeacherProfileView view = teacherSpaceService.updateTeacherProfile(effectiveTeacherId, request);
        return ResponseEntity.ok(ApiResponse.success("Teacher profile updated successfully", view));
    }

    @GetMapping("/staff")
    @Operation(summary = "List all teaching assistants / staff in the authenticated teacher's space")
    public ResponseEntity<ApiResponse<List<TeacherStaffView>>> listStaff() {
        UUID effectiveTeacherId = teacherScope.requireEffectiveTeacherId();
        List<TeacherStaffView> staffList = teacherSpaceService.listStaffMembers(effectiveTeacherId);
        return ResponseEntity.ok(ApiResponse.success("Staff list retrieved successfully", staffList));
    }

    @GetMapping("/team")
    @Operation(summary = "List enriched team roster including assistant names, masked phones, status, and live permissions")
    public ResponseEntity<ApiResponse<List<TeamMemberView>>> listTeam() {
        UUID effectiveTeacherId = teacherScope.requireEffectiveTeacherId();
        List<TeamMemberView> team = teacherSpaceService.listTeamMembers(effectiveTeacherId);
        return ResponseEntity.ok(ApiResponse.success("Team roster retrieved successfully", team));
    }

    @PostMapping("/staff")
    @Operation(summary = "Bind an assistant (MODERATOR) to this teacher space (strictly 1 teacher per assistant)")
    public ResponseEntity<ApiResponse<TeacherStaffView>> addStaff(
            @Valid @RequestBody AddStaffRequest request) {
        UUID effectiveTeacherId = teacherScope.requireEffectiveTeacherId();
        TeacherStaffView view = teacherSpaceService.addStaffMember(effectiveTeacherId, request.staffUserId());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("Staff member added successfully", view));
    }

    @PostMapping("/staff/invite")
    @Operation(summary = "Invite/create a new assistant (MODERATOR) directly inside the authenticated teacher space with starter permissions")
    public ResponseEntity<ApiResponse<TeamMemberView>> inviteStaff(
            @Valid @RequestBody InviteStaffRequest request) {
        UUID effectiveTeacherId = teacherScope.requireEffectiveTeacherId();
        TeamMemberView view = teacherSpaceService.inviteStaffMember(effectiveTeacherId, request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("Staff member invited successfully", view));
    }

    @PatchMapping("/staff/{staffUserId}/disable")
    @Operation(summary = "Temporarily suspend/disable an assistant's membership in this space")
    public ResponseEntity<ApiResponse<TeacherStaffView>> disableStaff(
            @PathVariable UUID staffUserId) {
        UUID effectiveTeacherId = teacherScope.requireEffectiveTeacherId();
        TeacherStaffView view = teacherSpaceService.disableStaffMember(effectiveTeacherId, staffUserId);
        return ResponseEntity.ok(ApiResponse.success("Staff member disabled successfully", view));
    }

    @PatchMapping("/staff/{staffUserId}/enable")
    @Operation(summary = "Re-enable an assistant's active membership in this space")
    public ResponseEntity<ApiResponse<TeacherStaffView>> enableStaff(
            @PathVariable UUID staffUserId) {
        UUID effectiveTeacherId = teacherScope.requireEffectiveTeacherId();
        TeacherStaffView view = teacherSpaceService.enableStaffMember(effectiveTeacherId, staffUserId);
        return ResponseEntity.ok(ApiResponse.success("Staff member enabled successfully", view));
    }
}
