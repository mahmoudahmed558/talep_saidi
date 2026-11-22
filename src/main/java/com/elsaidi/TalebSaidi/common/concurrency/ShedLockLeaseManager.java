package com.elsaidi.TalebSaidi.common.concurrency;

import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Lightweight, zero-dependency distributed lease manager backed directly by the PostgreSQL
 * {@code shedlock} table created in {@code V005__platform.sql} (DB-010 Pattern 5, ASM-012).
 *
 * <p>Uses a single atomic {@code INSERT ... ON CONFLICT (name) DO UPDATE ... WHERE lock_until <= now}
 * statement so at most one cluster node holds a given scheduled-job lease at any point in time,
 * with automatic crash-recovery via {@code lock_until}.</p>
 */
@Slf4j
@Component
public class ShedLockLeaseManager {

    private final JdbcTemplate jdbcTemplate;
    private final String defaultNodeId;

    public ShedLockLeaseManager(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate, "jdbcTemplate must not be null");
        this.defaultNodeId = resolveNodeId();
    }

    /**
     * Attempts to atomically acquire (or take over an expired) distributed lease in {@code shedlock}.
     *
     * @param lockName      unique job lock name (<= 64 chars)
     * @param lockAtMostFor maximum lease duration before automatic crash-recovery expiration
     * @param nowUtc        authoritative server UTC timestamp
     * @param lockedBy      optional node identifier (defaults to current host/instance id)
     * @return {@code true} if the lease was acquired by this caller; {@code false} if held by another node
     */
    public boolean tryAcquire(String lockName, Duration lockAtMostFor, Instant nowUtc, String lockedBy) {
        Objects.requireNonNull(lockName, "lockName must not be null");
        Objects.requireNonNull(lockAtMostFor, "lockAtMostFor must not be null");
        Objects.requireNonNull(nowUtc, "nowUtc must not be null");
        if (lockName.isBlank() || lockName.length() > 64) {
            throw new IllegalArgumentException("lockName must be 1..64 characters");
        }
        if (lockAtMostFor.isNegative() || lockAtMostFor.isZero()) {
            throw new IllegalArgumentException("lockAtMostFor must be positive");
        }

        String owner = (lockedBy != null && !lockedBy.isBlank()) ? lockedBy.trim() : this.defaultNodeId;
        Timestamp nowTs = toUtcTimestamp(nowUtc);
        Timestamp lockUntilTs = toUtcTimestamp(nowUtc.plus(lockAtMostFor));

        String sql = """
                INSERT INTO shedlock (name, lock_until, locked_at, locked_by)
                VALUES (?, ?, ?, ?)
                ON CONFLICT (name) DO UPDATE
                SET lock_until = EXCLUDED.lock_until,
                    locked_at = EXCLUDED.locked_at,
                    locked_by = EXCLUDED.locked_by
                WHERE shedlock.lock_until <= ?
                RETURNING name
                """;

        List<String> acquired = jdbcTemplate.query(
                sql,
                (rs, rowNum) -> rs.getString("name"),
                lockName, lockUntilTs, nowTs, owner, nowTs
        );
        return !acquired.isEmpty();
    }

    public boolean tryAcquire(String lockName, Duration lockAtMostFor, Instant nowUtc) {
        return tryAcquire(lockName, lockAtMostFor, nowUtc, this.defaultNodeId);
    }

    /**
     * Releases a currently held lease owned by {@code lockedBy} by clamping {@code lock_until} to {@code nowUtc}
     * (or {@code nowUtc + lockAtLeastFor} if a minimum cooldown is requested).
     */
    public void release(String lockName, Instant nowUtc, Duration lockAtLeastFor, String lockedBy) {
        Objects.requireNonNull(lockName, "lockName must not be null");
        Objects.requireNonNull(nowUtc, "nowUtc must not be null");
        String owner = (lockedBy != null && !lockedBy.isBlank()) ? lockedBy.trim() : this.defaultNodeId;
        Duration minHold = (lockAtLeastFor != null && !lockAtLeastFor.isNegative()) ? lockAtLeastFor : Duration.ZERO;
        Timestamp releaseUntil = toUtcTimestamp(nowUtc.plus(minHold));

        jdbcTemplate.update(
                "UPDATE shedlock SET lock_until = LEAST(lock_until, ?) WHERE name = ? AND locked_by = ?",
                releaseUntil, lockName, owner);
    }

    public void release(String lockName, Instant nowUtc) {
        release(lockName, nowUtc, Duration.ZERO, this.defaultNodeId);
    }

    public String getDefaultNodeId() {
        return defaultNodeId;
    }

    private static Timestamp toUtcTimestamp(Instant instant) {
        // V005 shedlock columns are TIMESTAMP(3) without time zone — normalize canonically to UTC
        LocalDateTime utcDateTime = LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
        return Timestamp.valueOf(utcDateTime);
    }

    private static String resolveNodeId() {
        try {
            String host = InetAddress.getLocalHost().getHostName();
            return host + ":" + UUID.randomUUID().toString().substring(0, 8);
        } catch (Exception ex) {
            return "node:" + UUID.randomUUID().toString().substring(0, 8);
        }
    }
}
