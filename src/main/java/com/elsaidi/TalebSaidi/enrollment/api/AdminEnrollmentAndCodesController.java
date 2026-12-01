package com.elsaidi.TalebSaidi.enrollment.api;

import com.elsaidi.TalebSaidi.common.api.ApiResponse;
import com.elsaidi.TalebSaidi.common.api.PageResponse;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.common.security.rbac.SuperAdminOnly;
import com.elsaidi.TalebSaidi.enrollment.api.AdminEnrollmentOversightDtos.AdminActivationBatchView;
import com.elsaidi.TalebSaidi.enrollment.api.AdminEnrollmentOversightDtos.AdminEnrollmentRowView;
import com.elsaidi.TalebSaidi.enrollment.api.AdminEnrollmentOversightDtos.ExceptionalEnrollmentReasonRequest;
import com.elsaidi.TalebSaidi.enrollment.api.AdminEnrollmentOversightDtos.ExceptionalGrantEnrollmentRequest;
import com.elsaidi.TalebSaidi.enrollment.api.AdminEnrollmentOversightDtos.InspectActivationCodeRequest;
import com.elsaidi.TalebSaidi.enrollment.api.AdminEnrollmentOversightDtos.InspectActivationCodeView;
import com.elsaidi.TalebSaidi.enrollment.application.AdminEnrollmentOversightService;
import com.elsaidi.TalebSaidi.enrollment.domain.EnrollmentStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Super Admin Enrollments & Activation Codes Oversight API (Wave 07 — ISS-01).
 * Strictly enforces hash-only inspection (zero raw codes returned) and preserves course tenant ownership.
 */
@RestController
@RequestMapping("/api/v1/admin")
@RequiredArgsConstructor
@SuperAdminOnly
@Tag(name = "Admin Enrollments & Activation Codes", description = "Global batch statistics, hash-only code inspection, and audited exceptional enrollment actions")
public class AdminEnrollmentAndCodesController {

    private final AdminEnrollmentOversightService oversightService;

    @GetMapping("/activation-codes/batches")
    @Operation(summary = "List global activation code batch statistics without exposing raw codes")
    public ResponseEntity<ApiResponse<PageResponse<AdminActivationBatchView>>> listActivationBatches(
            @RequestParam(name = "teacherId", required = false) UUID teacherId,
            @RequestParam(name = "courseId", required = false) UUID courseId,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {
        return ResponseEntity.ok(ApiResponse.success(
                "Activation code batches retrieved successfully",
                oversightService.listActivationBatches(teacherId, courseId, page, size)));
    }

    @PostMapping("/activation-codes/inspect")
    @Operation(summary = "Inspect a single activation code status via HMAC hash without returning raw code or sibling codes")
    public ResponseEntity<ApiResponse<InspectActivationCodeView>> inspectCode(
            @Valid @RequestBody InspectActivationCodeRequest request,
            @AuthenticationPrincipal AuthenticatedUser actor) {
        return ResponseEntity.ok(ApiResponse.success(
                "Activation code inspected safely",
                oversightService.inspectActivationCode(request, actor)));
    }

    @GetMapping("/enrollments")
    @Operation(summary = "List global enrollments with masked student phones and tenant info")
    public ResponseEntity<ApiResponse<PageResponse<AdminEnrollmentRowView>>> listEnrollments(
            @RequestParam(name = "teacherId", required = false) UUID teacherId,
            @RequestParam(name = "courseId", required = false) UUID courseId,
            @RequestParam(name = "status", required = false) EnrollmentStatus status,
            @RequestParam(name = "q", required = false) String query,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {
        return ResponseEntity.ok(ApiResponse.success(
                "Enrollments retrieved successfully",
                oversightService.listGlobalEnrollments(teacherId, courseId, status, query, page, size)));
    }

    @PostMapping("/enrollments/exceptional-grant")
    @Operation(summary = "Grant an exceptional admin enrollment with mandatory reason (preserves course tenant ownership)")
    public ResponseEntity<ApiResponse<AdminEnrollmentRowView>> exceptionalGrant(
            @Valid @RequestBody ExceptionalGrantEnrollmentRequest request,
            @AuthenticationPrincipal AuthenticatedUser actor) {
        AdminEnrollmentRowView created = oversightService.exceptionalGrantEnrollment(request, actor);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("Exceptional enrollment granted successfully", created));
    }

    @PostMapping("/enrollments/{enrollmentId}/exceptional-revoke")
    @Operation(summary = "Revoke an enrollment exceptionally with mandatory reason and immediate media session revocation")
    public ResponseEntity<ApiResponse<AdminEnrollmentRowView>> exceptionalRevoke(
            @PathVariable UUID enrollmentId,
            @Valid @RequestBody ExceptionalEnrollmentReasonRequest request,
            @AuthenticationPrincipal AuthenticatedUser actor) {
        AdminEnrollmentRowView revoked = oversightService.exceptionalRevokeEnrollment(enrollmentId, request.reason(), actor);
        return ResponseEntity.ok(ApiResponse.success("Enrollment revoked successfully", revoked));
    }
}
