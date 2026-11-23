package com.elsaidi.TalebSaidi.platform.api;

import com.elsaidi.TalebSaidi.common.api.ApiResponse;
import com.elsaidi.TalebSaidi.common.security.rbac.SuperAdminOnly;
import com.elsaidi.TalebSaidi.platform.api.health.HealthDashboardView;
import com.elsaidi.TalebSaidi.platform.application.SystemHealthDashboardService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Super Admin Health Dashboard and Operational Health Bridge (ADM-005).
 * Strictly protected by @SuperAdminOnly; exposes comprehensive operational status
 * and metrics without leaking infrastructure credentials or private secrets.
 */
@RestController
@RequestMapping("/api/v1/admin/health")
@RequiredArgsConstructor
@SuperAdminOnly
@Tag(name = "Admin Health Dashboard", description = "Operational system health, component indicators, and resource metrics")
public class AdminHealthDashboardController {

    private final SystemHealthDashboardService healthService;

    @GetMapping("/dashboard")
    @Operation(summary = "Get aggregated safe system health dashboard (Database, Redis, Storage, Schedulers, Metrics)")
    public ResponseEntity<ApiResponse<HealthDashboardView>> getHealthDashboard() {
        HealthDashboardView dashboard = healthService.getHealthDashboard();
        return ResponseEntity.ok(ApiResponse.success("Health dashboard retrieved successfully", dashboard));
    }

    @GetMapping("/live")
    @Operation(summary = "Fast liveness probe check")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getLiveness() {
        boolean live = healthService.isLive();
        if (live) {
            return ResponseEntity.ok(ApiResponse.success("System is live", Map.of("live", true)));
        } else {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(ApiResponse.success("System is not live", Map.of("live", false)));
        }
    }

    @GetMapping("/ready")
    @Operation(summary = "Fast readiness probe check")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getReadiness() {
        boolean ready = healthService.isReady();
        if (ready) {
            return ResponseEntity.ok(ApiResponse.success("System is ready", Map.of("ready", true)));
        } else {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(ApiResponse.success("System is not ready", Map.of("ready", false)));
        }
    }
}
