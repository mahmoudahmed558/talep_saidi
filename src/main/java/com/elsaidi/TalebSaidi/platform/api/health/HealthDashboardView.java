package com.elsaidi.TalebSaidi.platform.api.health;

import java.time.Instant;
import java.util.List;

public record HealthDashboardView(
        SystemHealthStatus status,
        Instant timestamp,
        String environment,
        List<ComponentHealthView> components,
        List<SchedulerJobHealthView> schedulers,
        SystemMetricsView metrics
) {}
