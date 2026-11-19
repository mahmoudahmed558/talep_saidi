package com.elsaidi.TalebSaidi.identity.api;

import com.elsaidi.TalebSaidi.common.api.ApiResponse;
import com.elsaidi.TalebSaidi.identity.application.StudentRegistrationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoints for the Student Registration & OTP Verification flow (ID-005).
 * Contains zero business logic; delegates entirely to {@link StudentRegistrationService}.
 */
@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
@Tag(name = "Student Registration", description = "Student account registration and OTP verification endpoints")
public class StudentRegistrationController {

    private final StudentRegistrationService studentRegistrationService;

    @PostMapping({"/register", "/register/student"})
    @Operation(summary = "Register a new student account (PENDING) and dispatch OTP SMS")
    public ResponseEntity<ApiResponse<StudentRegistrationResponse>> registerStudent(
            @Valid @RequestBody StudentRegistrationRequest request) {
        StudentRegistrationResponse response = studentRegistrationService.registerStudent(request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success(
                        "Student registered successfully. Please verify the OTP sent to your phone.",
                        response
                ));
    }

    @PostMapping({"/register/verify", "/register/verify-otp"})
    @Operation(summary = "Verify registration OTP and activate student account")
    public ResponseEntity<ApiResponse<UserAccountView>> verifyRegistrationOtp(
            @Valid @RequestBody VerifyRegistrationOtpRequest request) {
        UserAccountView activated = studentRegistrationService.verifyRegistrationOtp(request);
        return ResponseEntity.ok(ApiResponse.success(
                "Phone verified and student account activated successfully.",
                activated
        ));
    }

    @PostMapping("/register/resend-otp")
    @Operation(summary = "Resend registration OTP for a pending student account")
    public ResponseEntity<ApiResponse<OtpDeliveryView>> resendRegistrationOtp(
            @Valid @RequestBody ResendRegistrationOtpRequest request) {
        OtpDeliveryView delivery = studentRegistrationService.resendRegistrationOtp(request);
        return ResponseEntity.ok(ApiResponse.success(
                "Verification OTP resent successfully.",
                delivery
        ));
    }
}
