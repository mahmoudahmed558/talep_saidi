package com.elsaidi.TalebSaidi.identity.application;

import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.common.config.RedisConfig;
import com.elsaidi.TalebSaidi.identity.infrastructure.UserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Single Active Session verification store with PostgreSQL ({@code users.active_session_id}) as the
 * authoritative source of truth and Redis ({@code taleb:session:{userId}}) as a best-effort read-through cache
 * (ID-010, D-013).
 * <p>
 * On Redis cache miss, flush, restart, or outage, lookups transparently fall back to PostgreSQL so revoked or
 * replaced sessions are always rejected immediately without relying on Redis uptime.
 */
@Slf4j
@Service
public class ActiveSessionStore {

    private final UserRepository userRepository;
    private final AppProperties appProperties;
    private volatile RedisTemplate<String, Object> redisTemplate;

    @Autowired
    public ActiveSessionStore(
            UserRepository userRepository,
            AppProperties appProperties,
            @Autowired(required = false) RedisTemplate<String, Object> redisTemplate) {
        this.userRepository = Objects.requireNonNull(userRepository, "userRepository must not be null");
        this.appProperties = Objects.requireNonNull(appProperties, "appProperties must not be null");
        this.redisTemplate = redisTemplate;
    }

    /**
     * Allows tests to swap or simulate Redis restart/outage deterministically.
     */
    public void setRedisTemplate(RedisTemplate<String, Object> redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    public void cacheActiveSession(UUID userId, UUID sessionId) {
        Objects.requireNonNull(userId, "userId must not be null");
        Objects.requireNonNull(sessionId, "sessionId must not be null");
        RedisTemplate<String, Object> redis = this.redisTemplate;
        if (redis == null) {
            return;
        }
        try {
            long ttlMinutes = Math.max(1, appProperties.getSecurity().getJwt().getAccessTokenExpirationMinutes());
            redis.opsForValue().set(key(userId), sessionId.toString(), Duration.ofMinutes(ttlMinutes));
        } catch (Exception ex) {
            log.debug("Redis unavailable while caching active session for userId={}; DB remains source of truth", userId);
        }
    }

    public void evictSession(UUID userId) {
        if (userId == null) {
            return;
        }
        RedisTemplate<String, Object> redis = this.redisTemplate;
        if (redis == null) {
            return;
        }
        try {
            redis.delete(key(userId));
        } catch (Exception ex) {
            log.debug("Redis unavailable while evicting active session for userId={}", userId);
        }
    }

    /**
     * Returns {@code true} iff {@code sessionId} matches the user's current active session and the user is ACTIVE.
     */
    public boolean isSessionActive(UUID userId, UUID sessionId) {
        if (userId == null || sessionId == null) {
            return false;
        }
        RedisTemplate<String, Object> redis = this.redisTemplate;
        if (redis != null) {
            try {
                Object cached = redis.opsForValue().get(key(userId));
                if (cached instanceof String cachedSessionId && !cachedSessionId.isBlank()) {
                    return sessionId.toString().equals(cachedSessionId);
                }
            } catch (Exception ex) {
                log.debug("Redis read failed for userId={}; falling back to PostgreSQL source of truth", userId);
            }
        }

        // Source of truth: PostgreSQL users.active_session_id (only for ACTIVE accounts)
        Optional<UUID> activeInDb = userRepository.findActiveSessionIdIfActive(userId);
        if (activeInDb.isEmpty()) {
            return false;
        }
        UUID dbSessionId = activeInDb.get();
        cacheActiveSession(userId, dbSessionId);
        return sessionId.equals(dbSessionId);
    }

    public static String key(UUID userId) {
        return RedisConfig.KEY_PREFIX_SESSION + userId;
    }
}
