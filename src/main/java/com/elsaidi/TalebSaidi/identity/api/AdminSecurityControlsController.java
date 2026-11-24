package com.elsaidi.TalebSaidi.identity.api;

import com.elsaidi.TalebSaidi.common.api.ApiResponse;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.common.security.rbac.SuperAdminOnly;
import com.elsaidi.TalebSaidi.identity.application.AdminOtpSecurityControlsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Super Admin endpoints for inspecting OTP anti-abuse telemetry and toggling the emergency SMS circuit breaker
 * («مفاتيح الحماية والطوارئ» — AD-05).
 */
@RestController
@RequestMapping("/api/v1/admin/security/otp-controls")
@RequiredArgsConstructor
@SuperAdminOnly
@Tag(name = "Admin Security Controls", description = "Super Admin OTP SMS anti-pumping controls and emergency circuit breaker")
public class AdminSecurityControlsController {

    private final AdminOtpSecurityControlsService otpSecurityControlsService;

    @GetMapping
    @Operation(summary = "Inspect live OTP rate-limiting caps, daily SMS count, and circuit breaker state")
    public ResponseEntity<ApiResponse<OtpSecurityControlsView>> getOtpControls() {
        OtpSecurityControlsView view = otpSecurityControlsService.getControlsSnapshot();
        return ResponseEntity.ok(ApiResponse.success("OTP security controls retrieved successfully", view));
    }

    @PutMapping("/circuit-breaker")
    @Operation(summary = "Open or close the emergency OTP SMS dispatch circuit breaker with mandatory audit reason")
    public ResponseEntity<ApiResponse<OtpSecurityControlsView>> updateCircuitBreaker(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @Valid @RequestBody UpdateOtpCircuitBreakerRequest request) {
        OtpSecurityControlsView view = otpSecurityControlsService.updateCircuitBreaker(request, actor);
        return ResponseEntity.ok(ApiResponse.success("OTP circuit breaker updated successfully", view));
    }
}
