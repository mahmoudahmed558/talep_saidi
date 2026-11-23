package com.elsaidi.TalebSaidi.platform.application;

import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.platform.api.health.ComponentHealthStatus;
import com.elsaidi.TalebSaidi.platform.api.health.ComponentHealthView;
import com.elsaidi.TalebSaidi.platform.api.health.HealthDashboardView;
import com.elsaidi.TalebSaidi.platform.api.health.SchedulerJobHealthView;
import com.elsaidi.TalebSaidi.platform.api.health.SystemHealthStatus;
import com.elsaidi.TalebSaidi.platform.api.health.SystemMetricsView;
import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.HikariPoolMXBean;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.io.File;
import java.lang.management.ManagementFactory;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Aggregated operational health dashboard service (ADM-005).
 * Bridges Spring Boot Actuator indicators, database connection pool, Redis cache status,
 * background scheduler lag, and JVM runtime metrics without leaking infrastructure secrets.
 */
@Slf4j
@Service
public class SystemHealthDashboardService {

    private final DataSource dataSource;
    private final JdbcTemplate jdbcTemplate;
    private final AppProperties appProperties;
    private final Environment environment;
    private final RedisConnectionFactory redisConnectionFactory;
    private final MeterRegistry meterRegistry;

    public SystemHealthDashboardService(
            DataSource dataSource,
            JdbcTemplate jdbcTemplate,
            AppProperties appProperties,
            Environment environment,
            @Autowired(required = false) RedisConnectionFactory redisConnectionFactory,
            @Autowired(required = false) MeterRegistry meterRegistry) {
        this.dataSource = dataSource;
        this.jdbcTemplate = jdbcTemplate;
        this.appProperties = appProperties;
        this.environment = environment;
        this.redisConnectionFactory = redisConnectionFactory;
        this.meterRegistry = meterRegistry;
    }

    public HealthDashboardView getHealthDashboard() {
        Instant now = Instant.now();
        List<ComponentHealthView> components = new ArrayList<>();

        // 1. Database Health
        ComponentHealthView dbHealth = checkDatabaseHealth();
        components.add(dbHealth);

        // 2. Redis Cache Health
        ComponentHealthView redisHealth = checkRedisHealth();
        components.add(redisHealth);

        // 3. Storage Health
        ComponentHealthView storageHealth = checkStorageHealth();
        components.add(storageHealth);

        // 4. Video Provider Health
        ComponentHealthView videoHealth = checkVideoProviderHealth();
        components.add(videoHealth);

        // 5. Scheduler & Job Lag
        List<SchedulerJobHealthView> schedulers = checkSchedulerJobs(now);

        // 6. Metrics & Resources
        SystemMetricsView metrics = collectSystemMetrics();

        // 7. Overall System Status
        SystemHealthStatus overallStatus;
        if (dbHealth.status() == ComponentHealthStatus.DOWN) {
            overallStatus = SystemHealthStatus.UNHEALTHY;
        } else if (redisHealth.status() == ComponentHealthStatus.DOWN
                || storageHealth.status() == ComponentHealthStatus.DEGRADED
                || dbHealth.status() == ComponentHealthStatus.DEGRADED) {
            overallStatus = SystemHealthStatus.DEGRADED;
        } else {
            overallStatus = SystemHealthStatus.HEALTHY;
        }

        String activeProfile = environment.getActiveProfiles().length > 0
                ? String.join(",", environment.getActiveProfiles())
                : "default";

        return new HealthDashboardView(
                overallStatus,
                now,
                activeProfile,
                components,
                schedulers,
                metrics
        );
    }

    public boolean isLive() {
        try {
            Integer result = jdbcTemplate.queryForObject("SELECT 1", Integer.class);
            return result != null && result == 1;
        } catch (Exception ex) {
            log.warn("Liveness probe failed: {}", ex.getMessage());
            return false;
        }
    }

    public boolean isReady() {
        return isLive();
    }

    private ComponentHealthView checkDatabaseHealth() {
        long start = System.currentTimeMillis();
        Map<String, Object> details = new LinkedHashMap<>();
        try {
            Integer testResult = jdbcTemplate.queryForObject("SELECT 1", Integer.class);
            long latency = System.currentTimeMillis() - start;

            try (Connection conn = dataSource.getConnection()) {
                DatabaseMetaData meta = conn.getMetaData();
                details.put("productName", meta.getDatabaseProductName());
                details.put("databaseMajorVersion", meta.getDatabaseMajorVersion());
                details.put("databaseMinorVersion", meta.getDatabaseMinorVersion());
            }

            if (dataSource instanceof HikariDataSource hikari) {
                HikariPoolMXBean pool = hikari.getHikariPoolMXBean();
                if (pool != null) {
                    details.put("activeConnections", pool.getActiveConnections());
                    details.put("idleConnections", pool.getIdleConnections());
                    details.put("totalConnections", pool.getTotalConnections());
                    details.put("threadsAwaitingConnection", pool.getThreadsAwaitingConnection());
                }
                details.put("maximumPoolSize", hikari.getMaximumPoolSize());
            }

            if (testResult != null && testResult == 1) {
                return ComponentHealthView.up("DATABASE", latency, "PostgreSQL database responsive", details);
            } else {
                return ComponentHealthView.degraded("DATABASE", latency, "Unexpected ping query output", details);
            }
        } catch (Exception ex) {
            long latency = System.currentTimeMillis() - start;
            log.error("Database health check failed: {}", ex.getMessage());
            details.put("error", "Database connection error");
            return ComponentHealthView.down("DATABASE", latency, "Database unreachable", details);
        }
    }

    private ComponentHealthView checkRedisHealth() {
        if (redisConnectionFactory == null) {
            return ComponentHealthView.degraded("REDIS_CACHE", 0L, "Redis not configured", Map.of("configured", false));
        }

        long start = System.currentTimeMillis();
        Map<String, Object> details = new LinkedHashMap<>();
        try {
            try (RedisConnection conn = redisConnectionFactory.getConnection()) {
                String ping = conn.ping();
                long latency = System.currentTimeMillis() - start;
                details.put("pingResponse", ping);
                details.put("configured", true);
                return ComponentHealthView.up("REDIS_CACHE", latency, "Redis cache connected", details);
            }
        } catch (Exception ex) {
            long latency = System.currentTimeMillis() - start;
            log.warn("Redis health check failed (operating in resilient fail-open mode): {}", ex.getMessage());
            details.put("configured", true);
            details.put("failOpenFallbackActive", true);
            details.put("warning", "Redis unreachable, continuing with database fallback");
            return ComponentHealthView.degraded("REDIS_CACHE", latency, "Redis unavailable (Fail-Open active)", details);
        }
    }

    private ComponentHealthView checkStorageHealth() {
        File partition = new File(".");
        long free = partition.getFreeSpace();
        long total = partition.getTotalSpace();
        double usedPercent = total > 0 ? ((double) (total - free) / total) * 100.0 : 0.0;

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("freeBytes", free);
        details.put("totalBytes", total);
        details.put("usedPercent", Math.round(usedPercent * 10.0) / 10.0);

        // Consider degraded if free disk space is less than 500 MB
        boolean lowSpace = free > 0 && free < 500L * 1024 * 1024;
        if (lowSpace) {
            return ComponentHealthView.degraded("STORAGE", 0L, "Low disk space warning", details);
        }
        return ComponentHealthView.up("STORAGE", 0L, "Storage space adequate", details);
    }

    private ComponentHealthView checkVideoProviderHealth() {
        Map<String, Object> details = new LinkedHashMap<>();
        String provider = appProperties.getVideo() != null ? appProperties.getVideo().getProvider() : "unknown";
        details.put("provider", provider);
        // Never expose API keys or token secrets in details
        return ComponentHealthView.up("VIDEO_PROVIDER", 0L, "Video provider configured (" + provider + ")", details);
    }

    private List<SchedulerJobHealthView> checkSchedulerJobs(Instant now) {
        List<SchedulerJobHealthView> schedulers = new ArrayList<>();
        try {
            String sql = "SELECT name, lock_until, locked_at, locked_by FROM shedlock ORDER BY locked_at DESC LIMIT 10";
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql);
            for (Map<String, Object> row : rows) {
                String name = (String) row.get("name");
                Timestamp lockUntilTs = (Timestamp) row.get("lock_until");
                Timestamp lockedAtTs = (Timestamp) row.get("locked_at");
                String lockedBy = (String) row.get("locked_by");

                Instant lockedAt = lockedAtTs != null ? lockedAtTs.toInstant() : null;
                Instant lockUntil = lockUntilTs != null ? lockUntilTs.toInstant() : null;

                Long lagSeconds = lockedAt != null ? Math.max(0, now.getEpochSecond() - lockedAt.getEpochSecond()) : null;
                String status = (lockUntil != null && lockUntil.isAfter(now)) ? "RUNNING_OR_HELD" : "IDLE";

                schedulers.add(new SchedulerJobHealthView(
                        name,
                        status,
                        lockedAt,
                        lockUntil,
                        lockedBy,
                        lagSeconds
                ));
            }
        } catch (Exception ex) {
            log.warn("Could not query shedlock table for scheduler status: {}", ex.getMessage());
        }
        return schedulers;
    }

    private SystemMetricsView collectSystemMetrics() {
        Runtime runtime = Runtime.getRuntime();
        long heapMax = runtime.maxMemory();
        long heapTotal = runtime.totalMemory();
        long heapFree = runtime.freeMemory();
        long heapUsed = heapTotal - heapFree;

        long nonHeapUsed = 0L;
        try {
            nonHeapUsed = ManagementFactory.getMemoryMXBean().getNonHeapMemoryUsage().getUsed();
        } catch (Exception ignored) {}

        int activeThreads = ManagementFactory.getThreadMXBean().getThreadCount();
        long uptimeSeconds = ManagementFactory.getRuntimeMXBean().getUptime() / 1000;

        File root = new File(".");
        long freeDisk = root.getFreeSpace();
        long totalDisk = root.getTotalSpace();

        Integer activeConns = null;
        Integer idleConns = null;
        Integer maxConns = null;
        if (dataSource instanceof HikariDataSource hikari) {
            HikariPoolMXBean pool = hikari.getHikariPoolMXBean();
            if (pool != null) {
                activeConns = pool.getActiveConnections();
                idleConns = pool.getIdleConnections();
            }
            maxConns = hikari.getMaximumPoolSize();
        }

        Double systemCpu = null;
        Double processCpu = null;
        if (meterRegistry != null) {
            Gauge sysGauge = meterRegistry.find("system.cpu.usage").gauge();
            if (sysGauge != null) {
                systemCpu = Math.round(sysGauge.value() * 1000.0) / 1000.0;
            }
            Gauge procGauge = meterRegistry.find("process.cpu.usage").gauge();
            if (procGauge != null) {
                processCpu = Math.round(procGauge.value() * 1000.0) / 1000.0;
            }
        }

        return new SystemMetricsView(
                systemCpu,
                processCpu,
                uptimeSeconds,
                heapUsed,
                heapMax,
                nonHeapUsed,
                activeThreads,
                freeDisk,
                totalDisk,
                activeConns,
                idleConns,
                maxConns
        );
    }
}
