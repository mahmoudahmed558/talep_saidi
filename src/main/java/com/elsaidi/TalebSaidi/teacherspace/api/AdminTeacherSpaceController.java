package com.elsaidi.TalebSaidi.teacherspace.api;

import com.elsaidi.TalebSaidi.common.api.ApiResponse;
import com.elsaidi.TalebSaidi.common.security.rbac.SuperAdminOnly;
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
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Super-Admin endpoints for establishing, activating, suspending, and setting limits
 * on teacher space tenants (TEN-001, TEN-005, ADM-001).
 */
@RestController
@RequestMapping("/api/v1/admin/teachers")
@RequiredArgsConstructor
@SuperAdminOnly
@Tag(name = "Admin Teacher Space Management", description = "Tenant provisioning, limits, and lifecycle operations")
public class AdminTeacherSpaceController {

    private final TeacherSpaceService teacherSpaceService;
    private final TeacherQuotaService teacherQuotaService;

    @PostMapping
    @Operation(summary = "Establish a new teacher space tenant for an existing TEACHER account")
    public ResponseEntity<ApiResponse<TeacherProfileView>> createTeacherSpace(
            @Valid @RequestBody CreateTeacherSpaceRequest request) {
        TeacherProfileView view = teacherSpaceService.createTeacherSpace(request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("Teacher space created successfully", view));
    }

    @GetMapping("/{teacherId}")
    @Operation(summary = "Retrieve teacher space details by teacherId")
    public ResponseEntity<ApiResponse<TeacherProfileView>> getTeacherSpace(
            @PathVariable UUID teacherId) {
        TeacherProfileView view = teacherSpaceService.getTeacherProfile(teacherId);
        return ResponseEntity.ok(ApiResponse.success("Teacher space retrieved successfully", view));
    }

    @GetMapping("/{teacherId}/quotas")
    @Operation(summary = "Inspect live quota limits and consumption for a teacher space")
    public ResponseEntity<ApiResponse<TeacherQuotaUsageView>> getTeacherQuotas(
            @PathVariable UUID teacherId) {
        TeacherQuotaUsageView usage = teacherQuotaService.getQuotaUsage(teacherId);
        return ResponseEntity.ok(ApiResponse.success("Teacher space quotas retrieved successfully", usage));
    }

    @PatchMapping("/{teacherId}/activate")
    @Operation(summary = "Activate a suspended teacher space")
    public ResponseEntity<ApiResponse<TeacherProfileView>> activateTeacherSpace(
            @PathVariable UUID teacherId) {
        TeacherProfileView view = teacherSpaceService.activateTeacherSpace(teacherId);
        return ResponseEntity.ok(ApiResponse.success("Teacher space activated successfully", view));
    }

    @PatchMapping("/{teacherId}/suspend")
    @Operation(summary = "Suspend an active teacher space")
    public ResponseEntity<ApiResponse<TeacherProfileView>> suspendTeacherSpace(
            @PathVariable UUID teacherId) {
        TeacherProfileView view = teacherSpaceService.suspendTeacherSpace(teacherId);
        return ResponseEntity.ok(ApiResponse.success("Teacher space suspended successfully", view));
    }

    @PatchMapping("/{teacherId}/limits")
    @Operation(summary = "Update capacity limits (max students, max staff) for a teacher space")
    public ResponseEntity<ApiResponse<TeacherProfileView>> updateLimits(
            @PathVariable UUID teacherId,
            @Valid @RequestBody UpdateTeacherLimitsRequest request) {
        TeacherProfileView view = teacherSpaceService.updateTeacherLimits(teacherId, request);
        return ResponseEntity.ok(ApiResponse.success("Teacher space limits updated successfully", view));
    }
}
