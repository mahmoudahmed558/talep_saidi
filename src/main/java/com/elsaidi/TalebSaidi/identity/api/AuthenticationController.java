package com.elsaidi.TalebSaidi.identity.api;

import com.elsaidi.TalebSaidi.common.api.ApiError;
import com.elsaidi.TalebSaidi.common.api.ApiResponse;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.identity.application.AuthenticationService;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

/**
 * REST controller for login, token refresh, logout and password change (ID-006..ID-009).
 * Contains zero business logic; delegates entirely to application services.
 */
@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
@Tag(name = "Authentication", description = "Login, token refresh, logout and password management endpoints")
public class AuthenticationController {

    private final AuthenticationService authenticationService;
    private final PasswordHashService passwordHashService;
    private final RefreshCookieSupport cookieSupport;

    @PostMapping("/login")
    @Operation(summary = "Authenticate; returns an access token and sets the HttpOnly refresh cookie")
    public ResponseEntity<ApiResponse<LoginResponse>> login(
            @Valid @RequestBody LoginRequest request,
            HttpServletRequest httpRequest) {
        LoginRequest enriched = request.withFallbackDevice(
                httpRequest.getHeader("X-Device-Fingerprint"),
                httpRequest.getHeader("X-Device-Label"));
        AuthenticationService.LoginOutcome outcome = authenticationService.login(enriched);
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookieSupport.build(outcome.refreshToken().rawToken()))
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(ApiResponse.success("Login successful", outcome.body()));
    }

    @PostMapping("/refresh")
    @Operation(summary = "Rotate the refresh cookie and issue a new access token")
    public ResponseEntity<Object> refresh(HttpServletRequest request) {
        cookieSupport.assertCsrfSafe(request);
        String raw = cookieSupport.extract(request);
        if (raw == null) {
            throw new BusinessException(ErrorCode.SESSION_EXPIRED, "Session has expired. Please log in again");
        }
        try {
            AuthenticationService.RefreshOutcome outcome = authenticationService.refresh(raw);
            return ResponseEntity.ok()
                    .header(HttpHeaders.SET_COOKIE, cookieSupport.build(outcome.refreshToken().rawToken()))
                    .header(HttpHeaders.CACHE_CONTROL, "no-store")
                    .body(ApiResponse.success("Token refreshed", outcome.body()));
        } catch (BusinessException ex) {
            // A rejected refresh token is useless; instruct the browser to drop the cookie.
            ErrorCode code = ex.getErrorCode();
            ApiError error = ApiError.builder()
                    .status(code.getHttpStatus().value())
                    .code(code.getCode())
                    .message(ex.getMessage())
                    .path(request.getRequestURI())
                    .timestamp(Instant.now())
                    .build();
            return ResponseEntity.status(code.getHttpStatus())
                    .header(HttpHeaders.SET_COOKIE, cookieSupport.clear())
                    .body(error);
        }
    }

    @PostMapping("/logout")
    @Operation(summary = "Idempotently log out using the bearer token and/or the refresh cookie")
    public ResponseEntity<ApiResponse<Void>> logout(
            @AuthenticationPrincipal AuthenticatedUser principal,
            HttpServletRequest request) {
        String raw = cookieSupport.extract(request);
        if (principal == null && raw != null) {
            cookieSupport.assertCsrfSafe(request);
        }
        authenticationService.logout(principal, raw);
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookieSupport.clear())
                .body(ApiResponse.success("Logged out successfully", null));
    }

    @PostMapping("/change-password")
    @Operation(summary = "Change the authenticated user's password and revoke all sessions")
    public ResponseEntity<ApiResponse<Void>> changePassword(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @Valid @RequestBody ChangePasswordRequest request) {
        passwordHashService.changePassword(principal.userId(), request.currentPassword(), request.newPassword());
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookieSupport.clear())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(ApiResponse.success("Password changed successfully", null));
    }
}
