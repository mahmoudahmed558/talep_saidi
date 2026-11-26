package com.elsaidi.TalebSaidi.platform.infrastructure;

import com.elsaidi.TalebSaidi.common.config.AppProperties;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Exports Taleb Saidi custom business & SLI gauges to Micrometer / Prometheus (OPS-008, OPS-013, final.pdf p. 115).
 * Uses a bounded 15-second TTL snapshot cache so frequent Prometheus scrapes never add load to PostgreSQL
 * during peak 2,000-student exam windows.
 */
@Slf4j
@Component
public class PlatformOperationalMetricsBinder implements MeterBinder {

    private static final long SNAPSHOT_TTL_NANOS = Duration.ofSeconds(15).toNanos();

    private final JdbcTemplate jdbcTemplate;
    private final AppProperties appProperties;
    private volatile MetricsSnapshot cachedSnapshot = new MetricsSnapshot(0, 0, 0, 0L);

    public PlatformOperationalMetricsBinder(JdbcTemplate jdbcTemplate, AppProperties appProperties) {
        this.jdbcTemplate = jdbcTemplate;
        this.appProperties = appProperties;
    }

    @Override
    public void bindTo(MeterRegistry registry) {
        Gauge.builder("taleb.exam.attempts.active", this, b -> b.snapshot().activeAttempts())
                .description("Number of currently IN_PROGRESS exam and homework attempts")
                .register(registry);

        Gauge.builder("taleb.exam.attempts.pending_manual", this, b -> b.snapshot().pendingManualAttempts())
                .description("Number of submitted attempts waiting in the manual essay grading queue")
                .register(registry);

        Gauge.builder("taleb.exam.autosubmit.overdue", this, b -> b.snapshot().overdueAttempts())
                .description("Number of expired IN_PROGRESS attempts overdue beyond auto-submit grace window (>120s)")
                .register(registry);

        Gauge.builder("taleb.security.otp.circuit_breaker", this,
                        b -> b.appProperties.getRateLimit().isOtpCircuitBreakerOpen() ? 1.0 : 0.0)
                .description("1 when the emergency OTP SMS circuit breaker is open, 0 otherwise")
                .register(registry);
    }

    MetricsSnapshot snapshot() {
        long now = System.nanoTime();
        MetricsSnapshot current = this.cachedSnapshot;
        if (current.capturedAtNanos() > 0 && (now - current.capturedAtNanos()) < SNAPSHOT_TTL_NANOS) {
            return current;
        }
        synchronized (this) {
            current = this.cachedSnapshot;
            if (current.capturedAtNanos() > 0 && (now - current.capturedAtNanos()) < SNAPSHOT_TTL_NANOS) {
                return current;
            }
            MetricsSnapshot refreshed = querySnapshot(now);
            this.cachedSnapshot = refreshed;
            return refreshed;
        }
    }

    private MetricsSnapshot querySnapshot(long nowNanos) {
        try {
            return jdbcTemplate.queryForObject("""
                    SELECT
                        COUNT(*) FILTER (WHERE status = 'IN_PROGRESS') AS active_cnt,
                        COUNT(*) FILTER (WHERE status = 'PENDING_MANUAL') AS pending_manual_cnt,
                        COUNT(*) FILTER (WHERE status = 'IN_PROGRESS' AND deadline_at < NOW() - INTERVAL '2 minutes') AS overdue_cnt
                    FROM exam_attempts
                    """,
                    (rs, rowNum) -> new MetricsSnapshot(
                            rs.getLong("active_cnt"),
                            rs.getLong("pending_manual_cnt"),
                            rs.getLong("overdue_cnt"),
                            nowNanos));
        } catch (Exception ex) {
            log.debug("Operational metrics snapshot skipped cleanly: {}", ex.getMessage());
            return new MetricsSnapshot(0, 0, 0, nowNanos);
        }
    }

    record MetricsSnapshot(long activeAttempts, long pendingManualAttempts, long overdueAttempts, long capturedAtNanos) {
    }
}
