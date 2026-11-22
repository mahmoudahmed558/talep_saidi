package com.elsaidi.TalebSaidi.media.application;

import com.elsaidi.TalebSaidi.common.config.AppProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tracks active student media playback sessions and course-level revocation cutoffs in Redis
 * (with automatic in-memory fallback when Redis is unreachable) to enforce immediate cache invalidation
 * and post-revocation access blocking (LRN-004).
 *
 * <p><strong>Cache keys managed:</strong>
 * <ul>
 *   <li>{@code media:sessions:{studentId}:{courseId}} — Set of active {@code providerVideoId}s granted to the student.</li>
 *   <li>{@code media:revoked:{studentId}:{courseId}} — Epoch millis cutoff recorded on revocation/suspension.</li>
 *   <li>{@code enrollment:access:{studentId}:{courseId}} — Evicted on revocation/suspension (cache invalidation).</li>
 * </ul>
 * </p>
 */
@Slf4j
@Service
public class ActiveMediaSessionRegistry {

    private static final String SESSION_KEY_PREFIX = "media:sessions:";
    private static final String REVOKED_KEY_PREFIX = "media:revoked:";
    private static final String ENROLLMENT_ACCESS_CACHE_PREFIX = "enrollment:access:";

    private final StringRedisTemplate redisTemplate;
    private final AppProperties appProperties;

    // Local fallback maps (always updated alongside Redis for resilient fail-safe revocation even during Redis outage)
    private final Map<String, Set<String>> localActiveSessions = new ConcurrentHashMap<>();
    private final Map<String, Long> localRevokedAtMillis = new ConcurrentHashMap<>();

    @Autowired
    public ActiveMediaSessionRegistry(
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            AppProperties appProperties) {
        this(redisTemplateProvider.getIfAvailable(), appProperties);
    }

    public ActiveMediaSessionRegistry(StringRedisTemplate redisTemplate, AppProperties appProperties) {
        this.redisTemplate = redisTemplate;
        this.appProperties = Objects.requireNonNull(appProperties, "appProperties must not be null");
    }

    /**
     * Registers an active signed playback session granted to a student for a course.
     */
    public void registerActivePlaybackSession(
            UUID studentId,
            UUID courseId,
            String providerVideoId,
            Instant expiresAt) {
        if (studentId == null || courseId == null || providerVideoId == null || providerVideoId.isBlank()) {
            return;
        }
        String compositeKey = compositeKey(studentId, courseId);
        String trimmedVideoId = providerVideoId.trim();
        localActiveSessions.computeIfAbsent(compositeKey, k -> ConcurrentHashMap.newKeySet()).add(trimmedVideoId);

        if (redisTemplate != null) {
            try {
                String sessionKey = SESSION_KEY_PREFIX + compositeKey;
                redisTemplate.opsForSet().add(sessionKey, trimmedVideoId);
                Duration ttl = resolveSessionTtl(expiresAt);
                redisTemplate.expire(sessionKey, ttl);
            } catch (Exception ex) {
                log.debug("Redis unavailable while registering active media session (using local fallback): {}", ex.getMessage());
            }
        }
    }

    /**
     * Atomically invalidates cached enrollment/media session entries for {@code (studentId, courseId)},
     * records the revocation cutoff timestamp, and returns all active {@code providerVideoId}s that
     * were granted to this student for provider-side revocation.
     */
    public Set<String> revokeCourseAccess(UUID studentId, UUID courseId, Instant revokedAt) {
        if (studentId == null || courseId == null) {
            return Collections.emptySet();
        }
        String compositeKey = compositeKey(studentId, courseId);
        long cutoffMillis = (revokedAt != null ? revokedAt : Instant.now()).toEpochMilli();

        Set<String> activeVideoIds = new LinkedHashSet<>();
        Set<String> localSet = localActiveSessions.remove(compositeKey);
        if (localSet != null) {
            activeVideoIds.addAll(localSet);
        }
        localRevokedAtMillis.put(compositeKey, cutoffMillis);

        if (redisTemplate != null) {
            try {
                String sessionKey = SESSION_KEY_PREFIX + compositeKey;
                Set<String> redisMembers = redisTemplate.opsForSet().members(sessionKey);
                if (redisMembers != null) {
                    activeVideoIds.addAll(redisMembers);
                }
                // Explicit cache invalidation for active media sessions & any enrollment access cache entry
                redisTemplate.delete(java.util.List.of(
                        sessionKey,
                        ENROLLMENT_ACCESS_CACHE_PREFIX + compositeKey
                ));
                // Record revocation cutoff timestamp in Redis for cross-instance enforcement
                long maxWindowMinutes = Math.max(60, appProperties.getVideo().getSignedUrlMaxMinutes());
                redisTemplate.opsForValue().set(
                        REVOKED_KEY_PREFIX + compositeKey,
                        String.valueOf(cutoffMillis),
                        Duration.ofMinutes(maxWindowMinutes)
                );
            } catch (Exception ex) {
                log.debug("Redis unavailable during media revocation cache invalidation (local cutoff enforced): {}", ex.getMessage());
            }
        }

        return Collections.unmodifiableSet(activeVideoIds);
    }

    /**
     * Checks whether a playback or attachment ticket issued at {@code issuedAt} has been invalidated
     * by a subsequent revocation/suspension for {@code (studentId, courseId)}.
     */
    public boolean isIssuedBeforeRevocation(UUID studentId, UUID courseId, Instant issuedAt) {
        if (studentId == null || courseId == null || issuedAt == null) {
            return false;
        }
        String compositeKey = compositeKey(studentId, courseId);
        long issuedMillis = issuedAt.toEpochMilli();

        Long localCutoff = localRevokedAtMillis.get(compositeKey);
        if (localCutoff != null && issuedMillis <= localCutoff) {
            return true;
        }

        if (redisTemplate != null) {
            try {
                String raw = redisTemplate.opsForValue().get(REVOKED_KEY_PREFIX + compositeKey);
                if (raw != null && !raw.isBlank()) {
                    long redisCutoff = Long.parseLong(raw.trim());
                    localRevokedAtMillis.put(compositeKey, redisCutoff);
                    return issuedMillis <= redisCutoff;
                }
            } catch (Exception ex) {
                log.debug("Redis unavailable while checking revocation cutoff (using local fallback): {}", ex.getMessage());
            }
        }
        return false;
    }

    /**
     * Clears any stale revocation cutoff when an enrollment is explicitly re-granted or reactivated.
     */
    public void clearRevocationMarker(UUID studentId, UUID courseId) {
        if (studentId == null || courseId == null) {
            return;
        }
        String compositeKey = compositeKey(studentId, courseId);
        localRevokedAtMillis.remove(compositeKey);
        if (redisTemplate != null) {
            try {
                redisTemplate.delete(java.util.List.of(
                        REVOKED_KEY_PREFIX + compositeKey,
                        ENROLLMENT_ACCESS_CACHE_PREFIX + compositeKey
                ));
            } catch (Exception ex) {
                log.debug("Redis unavailable while clearing revocation marker: {}", ex.getMessage());
            }
        }
    }

    public int getLocalActiveSessionCount(UUID studentId, UUID courseId) {
        if (studentId == null || courseId == null) {
            return 0;
        }
        Set<String> set = localActiveSessions.get(compositeKey(studentId, courseId));
        return set != null ? set.size() : 0;
    }

    public void clearLocalState() {
        localActiveSessions.clear();
        localRevokedAtMillis.clear();
    }

    private Duration resolveSessionTtl(Instant expiresAt) {
        if (expiresAt != null) {
            Duration remaining = Duration.between(Instant.now(), expiresAt);
            if (!remaining.isNegative() && !remaining.isZero()) {
                return remaining.plusMinutes(5);
            }
        }
        return Duration.ofMinutes(Math.max(30, appProperties.getVideo().getSignedUrlMaxMinutes()));
    }

    private static String compositeKey(UUID studentId, UUID courseId) {
        return studentId + ":" + courseId;
    }
}
