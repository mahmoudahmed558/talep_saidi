package com.elsaidi.TalebSaidi.common.security;

import com.elsaidi.TalebSaidi.common.config.RedisConfig;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Fixed-window rate limiter backed by Redis ({@code taleb:rate:*}) with automatic thread-safe
 * in-memory fallback when Redis is unreachable or unavailable (ID-012).
 */
@Slf4j
@Component
public class RateLimitStore {

    public record RateLimitDecision(
            boolean allowed,
            long currentCount,
            long limit,
            long retryAfterSeconds
    ) {
    }

    private static final class InMemoryWindow {
        long count;
        Instant expiresAt;

        InMemoryWindow(long count, Instant expiresAt) {
            this.count = count;
            this.expiresAt = expiresAt;
        }
    }

    private final ConcurrentHashMap<String, InMemoryWindow> fallbackBuckets = new ConcurrentHashMap<>();
    private volatile RedisTemplate<String, Object> redisTemplate;
    private volatile Clock clock = Clock.systemUTC();

    @Autowired
    public RateLimitStore(@Autowired(required = false) RedisTemplate<String, Object> redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    public void setClock(Clock clock) {
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    public void setRedisTemplate(RedisTemplate<String, Object> redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    /**
     * Clears in-memory fallback counters and active test Redis rate-limit keys (useful for test isolation).
     */
    public void resetLocalCounters() {
        fallbackBuckets.clear();
        RedisTemplate<String, Object> redis = this.redisTemplate;
        if (redis != null) {
            try {
                Set<String> keys = redis.keys(RedisConfig.KEY_PREFIX_RATE_LIMIT + "*");
                if (keys != null && !keys.isEmpty()) {
                    redis.delete(keys);
                }
            } catch (Exception ex) {
                log.debug("Redis unavailable while resetting rate-limit counters in test isolation");
            }
        }
    }

    /**
     * Releases 1 previously consumed unit from {@code bucketKey} (clamped at 0).
     * Used so successful authenticated logins behind shared CGNAT/study-center IPs do not exhaust
     * the IP's failed-login/in-flight brute-force budget.
     */
    public void release(String bucketKey) {
        Objects.requireNonNull(bucketKey, "bucketKey must not be null");
        String redisKey = RedisConfig.KEY_PREFIX_RATE_LIMIT + bucketKey;
        RedisTemplate<String, Object> redis = this.redisTemplate;
        if (redis != null) {
            try {
                Long remaining = redis.opsForValue().decrement(redisKey);
                if (remaining != null && remaining < 0L) {
                    redis.opsForValue().set(redisKey, 0L, Duration.ofSeconds(5));
                }
                return;
            } catch (Exception ex) {
                log.debug("Redis unavailable while releasing rate-limit key={}; updating local fallback", bucketKey);
            }
        }
        Instant now = Instant.now(clock);
        fallbackBuckets.computeIfPresent(bucketKey, (k, existing) -> {
            if (!now.isBefore(existing.expiresAt) || existing.count <= 1L) {
                return null;
            }
            existing.count -= 1L;
            return existing;
        });
    }

    /**
     * Non-destructively inspects the current count in {@code bucketKey} without consuming quota.
     */
    public long peekCount(String bucketKey) {
        Objects.requireNonNull(bucketKey, "bucketKey must not be null");
        String redisKey = RedisConfig.KEY_PREFIX_RATE_LIMIT + bucketKey;
        RedisTemplate<String, Object> redis = this.redisTemplate;
        if (redis != null) {
            try {
                Object val = redis.opsForValue().get(redisKey);
                if (val instanceof Number number) {
                    return Math.max(0L, number.longValue());
                }
                if (val != null) {
                    return Math.max(0L, Long.parseLong(val.toString()));
                }
                return 0L;
            } catch (Exception ex) {
                log.debug("Redis unavailable while peeking rate-limit key={}; inspecting local fallback", bucketKey);
            }
        }
        Instant now = Instant.now(clock);
        InMemoryWindow existing = fallbackBuckets.get(bucketKey);
        if (existing == null || !now.isBefore(existing.expiresAt)) {
            return 0L;
        }
        return Math.max(0L, existing.count);
    }

    /**
     * Consumes 1 unit from {@code bucketKey}. Returns {@code allowed=false} once {@code currentCount > limit}.
     */
    public RateLimitDecision tryConsume(String bucketKey, long limit, Duration window) {
        Objects.requireNonNull(bucketKey, "bucketKey must not be null");
        Objects.requireNonNull(window, "window must not be null");
        if (limit <= 0) {
            return new RateLimitDecision(false, 1, 0, Math.max(1L, window.toSeconds()));
        }

        String redisKey = RedisConfig.KEY_PREFIX_RATE_LIMIT + bucketKey;
        RedisTemplate<String, Object> redis = this.redisTemplate;
        if (redis != null) {
            try {
                Long count = redis.opsForValue().increment(redisKey);
                if (count != null) {
                    if (count == 1L) {
                        redis.expire(redisKey, window);
                    }
                    Long ttlSeconds = redis.getExpire(redisKey, TimeUnit.SECONDS);
                    long retryAfter = (ttlSeconds != null && ttlSeconds > 0) ? ttlSeconds : Math.max(1L, window.toSeconds());
                    boolean allowed = count <= limit;
                    return new RateLimitDecision(allowed, count, limit, allowed ? 0L : retryAfter);
                }
            } catch (Exception ex) {
                log.debug("Redis unavailable for rate-limit key={}; using thread-safe in-memory fallback", bucketKey);
            }
        }

        return tryConsumeInMemory(bucketKey, limit, window);
    }

    private RateLimitDecision tryConsumeInMemory(String bucketKey, long limit, Duration window) {
        Instant now = Instant.now(clock);
        final long[] capturedCount = new long[1];
        final long[] capturedRetryAfter = new long[1];

        fallbackBuckets.compute(bucketKey, (k, existing) -> {
            if (existing == null || !now.isBefore(existing.expiresAt)) {
                Instant expiresAt = now.plus(window);
                capturedCount[0] = 1L;
                capturedRetryAfter[0] = Math.max(1L, window.toSeconds());
                return new InMemoryWindow(1L, expiresAt);
            }
            existing.count += 1L;
            capturedCount[0] = existing.count;
            capturedRetryAfter[0] = Math.max(1L, Duration.between(now, existing.expiresAt).toSeconds());
            return existing;
        });

        boolean allowed = capturedCount[0] <= limit;
        return new RateLimitDecision(allowed, capturedCount[0], limit, allowed ? 0L : capturedRetryAfter[0]);
    }
}
