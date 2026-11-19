package com.elsaidi.TalebSaidi.identity.api;

import com.elsaidi.TalebSaidi.common.api.ApiResponse;
import com.elsaidi.TalebSaidi.identity.application.PasswordRecoveryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoints for OTP-based password recovery (ID-013).
 * Contains zero business logic; delegates completely to {@link PasswordRecoveryService}.
 */
@RestController
@RequestMapping("/api/v1/auth/password")
@RequiredArgsConstructor
@Tag(name = "Password Recovery", description = "OTP-verified password recovery and session revocation endpoints")
public class PasswordRecoveryController {

    private static final String GENERIC_FORGOT_MESSAGE =
            "If an active account is registered with this phone number, a verification code has been sent.";

    private final PasswordRecoveryService passwordRecoveryService;
    private final RefreshCookieSupport cookieSupport;

    @PostMapping("/forgot")
    @Operation(summary = "Request a RESET_PASSWORD OTP code (anti-enumeration generic response)")
    public ResponseEntity<ApiResponse<PasswordResetInitiatedResponse>> forgotPassword(
            @Valid @RequestBody ForgotPasswordRequest request) {
        PasswordResetInitiatedResponse response = passwordRecoveryService.initiatePasswordReset(request);
        return ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(ApiResponse.success(GENERIC_FORGOT_MESSAGE, response));
    }

    @PostMapping("/reset")
    @Operation(summary = "Verify RESET_PASSWORD OTP, update password hash, revoke all active sessions and refresh tokens")
    public ResponseEntity<ApiResponse<Void>> resetPassword(
            @Valid @RequestBody ResetPasswordRequest request) {
        passwordRecoveryService.resetPassword(request);
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookieSupport.clear())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(ApiResponse.success(
                        "Password has been reset successfully. Please log in with your new password.",
                        null
                ));
    }
}
