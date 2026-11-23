package com.elsaidi.TalebSaidi.identity.api;

import com.elsaidi.TalebSaidi.common.api.ApiResponse;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.common.security.rbac.SupportOrSuperAdmin;
import com.elsaidi.TalebSaidi.identity.application.SupportOperationsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Scoped support triage API strictly enforcing student-only targets, redacted views (no secrets/PII leaks),
 * mandatory reason audit logging, and policy-compliant OTP/device/session resets (TEN-007).
 */
@RestController
@RequestMapping("/api/v1/support")
@RequiredArgsConstructor
@SupportOrSuperAdmin
@Tag(name = "Support Operations Scope", description = "Bounded student triage, device/session reset, and audited OTP resend")
public class SupportOperationsController {

    private final SupportOperationsService supportOperationsService;

    @GetMapping("/scope")
    @Operation(summary = "Inspect the caller's bounded SUPPORT permission set and explicit restrictions")
    public ResponseEntity<ApiResponse<SupportScopeView>> getScope(
            @AuthenticationPrincipal AuthenticatedUser actor) {
        return ResponseEntity.ok(ApiResponse.success(
                "Support scope retrieved successfully",
                supportOperationsService.getSupportScope(actor)));
    }

    @GetMapping("/students/search")
    @Operation(summary = "Bounded search over STUDENT accounts only with mandatory audit reason")
    public ResponseEntity<ApiResponse<List<SupportStudentSummaryView>>> searchStudents(
            @RequestParam(name = "query", required = false) String query,
            @RequestParam(name = "reason", required = false) String reason,
            @RequestParam(name = "limit", defaultValue = "10") int limit,
            @AuthenticationPrincipal AuthenticatedUser actor) {
        List<SupportStudentSummaryView> results = supportOperationsService.searchStudents(query, reason, limit, actor);
        return ResponseEntity.ok(ApiResponse.success("Student search completed", results));
    }

    @GetMapping("/students/{studentId}")
    @Operation(summary = "Inspect redacted summary for a single STUDENT account with mandatory audit reason")
    public ResponseEntity<ApiResponse<SupportStudentSummaryView>> getStudentSummary(
            @PathVariable UUID studentId,
            @RequestParam(name = "reason", required = false) String reason,
            @AuthenticationPrincipal AuthenticatedUser actor) {
        SupportStudentSummaryView view = supportOperationsService.getStudentSummary(studentId, reason, actor);
        return ResponseEntity.ok(ApiResponse.success("Student support summary retrieved", view));
    }

    @PostMapping("/students/{studentId}/devices/reset")
    @Operation(summary = "Reset devices, active session, and refresh tokens for a STUDENT account (audited)")
    public ResponseEntity<ApiResponse<DeviceResetResponse>> resetStudentDevices(
            @PathVariable UUID studentId,
            @Valid @RequestBody SupportActionReasonRequest request,
            @AuthenticationPrincipal AuthenticatedUser actor) {
        DeviceResetResponse result = supportOperationsService.resetStudentDeviceAndSession(
                studentId, request.reason(), actor);
        return ResponseEntity.ok(ApiResponse.success("Student devices and active sessions reset successfully", result));
    }

    @PostMapping("/students/{studentId}/otp/resend")
    @Operation(summary = "Resend registration or recovery OTP for a STUDENT account per cooldown/abuse policy (audited)")
    public ResponseEntity<ApiResponse<OtpDeliveryView>> resendStudentOtp(
            @PathVariable UUID studentId,
            @Valid @RequestBody SupportResendOtpRequest request,
            @AuthenticationPrincipal AuthenticatedUser actor) {
        OtpDeliveryView view = supportOperationsService.resendStudentOtp(
                studentId, request.purpose(), request.reason(), actor);
        return ResponseEntity.ok(ApiResponse.success("OTP re-dispatched successfully", view));
    }

    @PostMapping("/students/{studentId}/unlock")
    @Operation(summary = "Unlock a temporarily locked STUDENT account caused by failed login attempts (audited)")
    public ResponseEntity<ApiResponse<SupportStudentSummaryView>> unlockStudentAccount(
            @PathVariable UUID studentId,
            @Valid @RequestBody SupportActionReasonRequest request,
            @AuthenticationPrincipal AuthenticatedUser actor) {
        SupportStudentSummaryView view = supportOperationsService.unlockStudentAccount(
                studentId, request.reason(), actor);
        return ResponseEntity.ok(ApiResponse.success("Student account unlocked successfully", view));
    }

    @GetMapping("/students/{studentId}/session")
    @Operation(summary = "Inspect redacted active session and device status for a STUDENT account (audited)")
    public ResponseEntity<ApiResponse<SupportStudentSessionView>> getStudentSessionDetails(
            @PathVariable UUID studentId,
            @RequestParam(name = "reason", required = false) String reason,
            @AuthenticationPrincipal AuthenticatedUser actor) {
        SupportStudentSessionView view = supportOperationsService.getStudentSessionDetails(
                studentId, reason, actor);
        return ResponseEntity.ok(ApiResponse.success("Student session details retrieved successfully", view));
    }
}
