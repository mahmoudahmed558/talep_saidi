package com.elsaidi.TalebSaidi.platform.api.health;

import java.time.Instant;

public record SchedulerJobHealthView(
        String jobName,
        String status,
        Instant lockedAt,
        Instant lockUntil,
        String lockedBy,
        Long lagSeconds
) {}
