package com.elsaidi.TalebSaidi.platform.api.health;

public record SystemMetricsView(
        Double systemCpuUsage,
        Double processCpuUsage,
        Long jvmUptimeSeconds,
        Long heapUsedBytes,
        Long heapMaxBytes,
        Long nonHeapUsedBytes,
        Integer activeThreads,
        Long freeDiskSpaceBytes,
        Long totalDiskSpaceBytes,
        Integer activeDbConnections,
        Integer idleDbConnections,
        Integer maxDbConnections
) {}
