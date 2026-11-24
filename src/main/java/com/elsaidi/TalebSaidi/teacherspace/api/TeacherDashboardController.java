package com.elsaidi.TalebSaidi.teacherspace.api;

import com.elsaidi.TalebSaidi.common.api.ApiResponse;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.common.security.StaffPermission;
import com.elsaidi.TalebSaidi.common.security.TeacherScope;
import com.elsaidi.TalebSaidi.common.security.rbac.TeacherOrModerator;
import com.elsaidi.TalebSaidi.teacherspace.application.TeacherDashboardService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Set;
import java.util.UUID;

/**
 * REST controller serving the unified teacher & assistant workspace dashboard («ديوان الأستاذ» — TEN-008).
 * Accessible to both active {@code TEACHER} space owners and bound {@code MODERATOR} assistants.
 */
@RestController
@RequestMapping("/api/v1/teacher/dashboard")
@RequiredArgsConstructor
@TeacherOrModerator
@Tag(name = "Teacher Dashboard", description = "Tenant-scoped teacher & moderator workspace summary («ديوان الأستاذ»)")
public class TeacherDashboardController {

    private final TeacherScope teacherScope;
    private final TeacherDashboardService teacherDashboardService;

    @GetMapping
    @Operation(summary = "Retrieve tenant-scoped teacher workspace dashboard («ديوان الأستاذ»)")
    public ResponseEntity<ApiResponse<TeacherDashboardView>> getWorkspaceDashboard(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @RequestParam(defaultValue = "5") int recentLimit) {
        if (principal == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        UUID effectiveTeacherId = teacherScope.requireEffectiveTeacherId();
        Set<StaffPermission> permissions = teacherScope.getEffectivePermissions();
        TeacherDashboardView view = teacherDashboardService.getDashboard(
                effectiveTeacherId,
                principal,
                permissions,
                recentLimit
        );
        return ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(ApiResponse.success("Teacher workspace dashboard retrieved successfully", view));
    }
}
