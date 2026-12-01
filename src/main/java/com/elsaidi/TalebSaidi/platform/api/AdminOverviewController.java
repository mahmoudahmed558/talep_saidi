package com.elsaidi.TalebSaidi.platform.api;

import com.elsaidi.TalebSaidi.common.api.ApiResponse;
import com.elsaidi.TalebSaidi.common.security.rbac.SuperAdminOnly;
import com.elsaidi.TalebSaidi.platform.application.AdminExecutiveOverviewService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Super Admin Executive + Ops Command Center endpoint (Wave 07 — ISS-01).
 */
@RestController
@RequestMapping("/api/v1/admin/overview")
@RequiredArgsConstructor
@SuperAdminOnly
@Tag(name = "Admin Executive Overview", description = "Cached business/educational KPIs combined with live system ops health")
public class AdminOverviewController {

    private final AdminExecutiveOverviewService overviewService;

    @GetMapping
    @Operation(summary = "Retrieve aggregated executive business KPIs + operational health metrics with source definitions")
    public ResponseEntity<ApiResponse<AdminExecutiveOverviewView>> getExecutiveOverview(
            @RequestParam(name = "periodDays", required = false, defaultValue = "30") Integer periodDays,
            @RequestParam(name = "refresh", required = false, defaultValue = "false") boolean refresh) {
        AdminExecutiveOverviewView view = overviewService.getExecutiveOverview(periodDays, refresh);
        return ResponseEntity.ok(ApiResponse.success("Executive overview retrieved successfully", view));
    }
}
