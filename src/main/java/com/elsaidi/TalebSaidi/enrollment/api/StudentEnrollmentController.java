package com.elsaidi.TalebSaidi.enrollment.api;

import com.elsaidi.TalebSaidi.common.api.ApiResponse;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.enrollment.application.ActivationCodeRedemptionService;
import com.elsaidi.TalebSaidi.enrollment.application.StudentEnrollmentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Endpoints for students to view their course subscriptions (ENR-001, S-02).
 */
@RestController
@RequestMapping("/api/v1/student")
@RequiredArgsConstructor
@Tag(name = "Student Enrollments", description = "Endpoints for students to browse their course enrollments")
public class StudentEnrollmentController {

    private final StudentEnrollmentService studentEnrollmentService;
    private final ActivationCodeRedemptionService activationCodeRedemptionService;

    @PostMapping("/activation-codes/redeem")
    @PreAuthorize("hasRole('STUDENT')")
    @Operation(summary = "Atomically redeem a single-use activation code to enroll in a course (ENR-003)")
    public ResponseEntity<ApiResponse<RedeemActivationCodeResponse>> redeemActivationCode(
            @Valid @RequestBody RedeemActivationCodeRequest request,
            @AuthenticationPrincipal AuthenticatedUser user) {
        if (user == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        RedeemActivationCodeResponse response = activationCodeRedemptionService.redeem(user.userId(), request);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore().mustRevalidate())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(ApiResponse.success("Activation code redeemed successfully", response));
    }

    @GetMapping("/enrollments")
    @PreAuthorize("hasRole('STUDENT')")
    @Operation(summary = "List all courses the current student is enrolled in")
    public ResponseEntity<ApiResponse<List<StudentEnrollmentView>>> getMyEnrollments(
            @AuthenticationPrincipal AuthenticatedUser user) {
        if (user == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        List<StudentEnrollmentView> enrollments = studentEnrollmentService.getMyEnrollments(user.userId());
        return ResponseEntity.ok(ApiResponse.success("Enrollments retrieved successfully", enrollments));
    }

    @GetMapping("/courses/{courseId}/enrollment")
    @PreAuthorize("hasRole('STUDENT')")
    @Operation(summary = "Get current student's enrollment details for a specific course")
    public ResponseEntity<ApiResponse<StudentEnrollmentView>> getMyEnrollmentForCourse(
            @PathVariable UUID courseId,
            @AuthenticationPrincipal AuthenticatedUser user) {
        if (user == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        StudentEnrollmentView view = studentEnrollmentService.getMyEnrollmentForCourse(user.userId(), courseId);
        return ResponseEntity.ok(ApiResponse.success("Course enrollment retrieved successfully", view));
    }
}
