package com.elsaidi.TalebSaidi.teacherspace.api;

import com.elsaidi.TalebSaidi.common.api.ApiResponse;
import com.elsaidi.TalebSaidi.common.api.PageResponse;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.common.security.rbac.SuperAdminOnly;
import com.elsaidi.TalebSaidi.teacherspace.application.TeacherQuotaService;
import com.elsaidi.TalebSaidi.teacherspace.application.TeacherSpaceService;
import com.elsaidi.TalebSaidi.teacherspace.domain.TeacherStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Super-Admin endpoints for establishing, onboarding, activating, suspending, and setting limits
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

    @GetMapping
    @Operation(summary = "List and search all teacher space tenants with pagination and status filters (ADM-001)")
    public ResponseEntity<ApiResponse<PageResponse<TeacherAdminView>>> listTeacherSpaces(
            @RequestParam(required = false) TeacherStatus status,
            @RequestParam(required = false) String query,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        PageResponse<TeacherAdminView> result = teacherSpaceService.listTeacherSpaces(status, query, page, size);
        return ResponseEntity.ok(ApiResponse.success("Teacher spaces listed successfully", result));
    }

    @PostMapping("/onboard")
    @Operation(summary = "Provision a brand new teacher account and space in one atomic transaction (ADM-001)")
    public ResponseEntity<ApiResponse<TeacherProfileView>> onboardTeacher(
            @Valid @RequestBody OnboardTeacherRequest request,
            @AuthenticationPrincipal AuthenticatedUser actor) {
        TeacherProfileView view = teacherSpaceService.onboardTeacher(request, actor);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("Teacher account and space provisioned successfully", view));
    }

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

    @PutMapping("/{teacherId}/quotas")
    @Operation(summary = "Update teacher space quota limits with mandatory audit reason (ADM-003)")
    public ResponseEntity<ApiResponse<TeacherQuotaUsageView>> updateTeacherQuotas(
            @PathVariable UUID teacherId,
            @Valid @RequestBody UpdateTeacherQuotasRequest request,
            @AuthenticationPrincipal AuthenticatedUser actor) {
        TeacherQuotaUsageView updated = teacherQuotaService.updateTeacherQuotas(teacherId, request, actor);
        return ResponseEntity.ok(ApiResponse.success("Teacher space quotas updated successfully", updated));
    }

    @PatchMapping("/{teacherId}/activate")
    @Operation(summary = "Activate a suspended teacher space (ADM-001)")
    public ResponseEntity<ApiResponse<TeacherProfileView>> activateTeacherSpace(
            @PathVariable UUID teacherId,
            @AuthenticationPrincipal AuthenticatedUser actor) {
        TeacherProfileView view = teacherSpaceService.activateTeacherSpace(teacherId, actor);
        return ResponseEntity.ok(ApiResponse.success("Teacher space activated successfully", view));
    }

    @PatchMapping("/{teacherId}/suspend")
    @Operation(summary = "Suspend an active teacher space with operational reason (ADM-001)")
    public ResponseEntity<ApiResponse<TeacherProfileView>> suspendTeacherSpace(
            @PathVariable UUID teacherId,
            @RequestBody(required = false) @Valid SuspendTeacherRequest request,
            @AuthenticationPrincipal AuthenticatedUser actor) {
        String reason = (request != null && request.reason() != null && !request.reason().isBlank())
                ? request.reason().trim()
                : "Super Admin administrative suspension";
        TeacherProfileView view = teacherSpaceService.suspendTeacherSpace(teacherId, reason, actor);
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

    @DeleteMapping("/{teacherId}")
    @Operation(summary = "Guarded against hard deletion: permanent deletion of teacher spaces is strictly forbidden (BR-13, ADM-001)")
    public ResponseEntity<Void> deleteTeacherSpace(@PathVariable UUID teacherId) {
        throw new BusinessException(
                ErrorCode.TEACHER_SPACE_DELETION_FORBIDDEN,
                "Permanent deletion of teacher spaces is strictly forbidden to preserve student enrollment history and content integrity. Use suspension instead."
        );
    }
}
