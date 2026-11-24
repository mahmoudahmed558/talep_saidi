package com.elsaidi.TalebSaidi.identity.api;

import com.elsaidi.TalebSaidi.common.api.ApiResponse;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.common.security.rbac.StudentOnly;
import com.elsaidi.TalebSaidi.identity.application.StudentAccountSelfService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Self-service student account management controller («ضبط حسابك» — A-06 & D-012).
 */
@RestController
@RequestMapping("/api/v1/student/account")
@RequiredArgsConstructor
@StudentOnly
@Tag(name = "Student Account Self-Service", description = "View student profile and execute D-012 self-service account deletion")
public class StudentAccountController {

    private final StudentAccountSelfService studentAccountSelfService;
    private final RefreshCookieSupport refreshCookieSupport;

    @GetMapping
    @Operation(summary = "Retrieve authenticated student's account and academic profile")
    public ResponseEntity<ApiResponse<UserAccountView>> getMyAccount(
            @AuthenticationPrincipal AuthenticatedUser principal) {
        if (principal == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        UserAccountView view = studentAccountSelfService.getOwnAccountProfile(principal.userId());
        return ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(ApiResponse.success("Student account profile retrieved successfully", view));
    }

    @DeleteMapping
    @Operation(summary = "Permanently delete and anonymize the authenticated student's account (D-012)")
    public ResponseEntity<ApiResponse<StudentAccountDeletionResponse>> deleteMyAccount(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @Valid @RequestBody DeleteStudentAccountRequest request) {
        return performDeletion(principal, request);
    }

    @PostMapping("/delete")
    @Operation(summary = "POST alias for self-service student account deletion (proxy/mobile-friendly)")
    public ResponseEntity<ApiResponse<StudentAccountDeletionResponse>> postDeleteMyAccount(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @Valid @RequestBody DeleteStudentAccountRequest request) {
        return performDeletion(principal, request);
    }

    private ResponseEntity<ApiResponse<StudentAccountDeletionResponse>> performDeletion(
            AuthenticatedUser principal,
            DeleteStudentAccountRequest request) {
        if (principal == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        StudentAccountDeletionResponse response =
                studentAccountSelfService.deleteOwnAccount(principal.userId(), request);
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, refreshCookieSupport.clear())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(ApiResponse.success("Student account deleted and anonymized successfully", response));
    }
}
