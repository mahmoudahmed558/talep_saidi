package com.elsaidi.TalebSaidi.media.application;

import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.enrollment.api.EnrollmentStatusChangedEvent;
import com.elsaidi.TalebSaidi.enrollment.domain.EnrollmentStatus;
import com.elsaidi.TalebSaidi.media.domain.VideoAsset;
import com.elsaidi.TalebSaidi.media.infrastructure.persistence.VideoAssetRepository;
import com.elsaidi.TalebSaidi.media.infrastructure.video.BunnyStreamVideoProvider;
import com.elsaidi.TalebSaidi.media.infrastructure.video.MockVideoProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("LRN-004: Active Media Session Revocation, Cache Invalidation & Bounded TTL Unit Tests")
class ActiveMediaSessionRevocationTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-11-22T12:00:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);

    private AppProperties appProperties;
    private MockVideoProvider mockProvider;
    private BunnyStreamVideoProvider bunnyProvider;
    private VideoAssetRepository videoAssetRepository;

    @BeforeEach
    void setUp() {
        appProperties = new AppProperties();
        appProperties.getVideo().setSignedUrlMinMinutes(30);
        appProperties.getVideo().setSignedUrlMaxMinutes(360);
        appProperties.getVideo().setSignedUrlExpirationMinutes(180);
        appProperties.getVideo().setDefaultAllowedCountries("EG");
        appProperties.getVideo().getBunny().setCdnHostname("vz-test-lrn004.b-cdn.net");
        appProperties.getVideo().getBunny().setTokenAuthKey("lrn004-bunny-token-secret-key");

        mockProvider = new MockVideoProvider(appProperties, FIXED_CLOCK);
        bunnyProvider = new BunnyStreamVideoProvider(appProperties, HttpClient.newHttpClient(), FIXED_CLOCK);
        videoAssetRepository = mock(VideoAssetRepository.class);
    }

    @Test
    @DisplayName("LRN-004: Revocation invalidates Redis session & enrollment access caches and enforces revocation cutoff")
    @SuppressWarnings("unchecked")
    void revocationInvalidatesRedisCachesAndRecordsCutoff() {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        SetOperations<String, String> setOps = mock(SetOperations.class);
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForSet()).thenReturn(setOps);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);

        UUID studentId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        String sessionKey = "media:sessions:" + studentId + ":" + courseId;
        String accessCacheKey = "enrollment:access:" + studentId + ":" + courseId;
        String revokedKey = "media:revoked:" + studentId + ":" + courseId;

        when(setOps.members(sessionKey)).thenReturn(Set.of("vid-1", "vid-2"));

        ActiveMediaSessionRegistry registry = new ActiveMediaSessionRegistry(redisTemplate, appProperties);
        registry.registerActivePlaybackSession(studentId, courseId, "vid-1", FIXED_NOW.plus(Duration.ofMinutes(30)));
        assertThat(registry.getLocalActiveSessionCount(studentId, courseId)).isEqualTo(1);

        Instant revokedAt = FIXED_NOW.plusSeconds(120);
        Set<String> invalidated = registry.revokeCourseAccess(studentId, courseId, revokedAt);

        assertThat(invalidated).containsExactlyInAnyOrder("vid-1", "vid-2");
        assertThat(registry.getLocalActiveSessionCount(studentId, courseId)).isZero();

        // Explicit Redis cache invalidation verified
        verify(redisTemplate).delete(List.of(sessionKey, accessCacheKey));
        verify(valueOps).set(eq(revokedKey), eq(String.valueOf(revokedAt.toEpochMilli())), any(Duration.class));

        // Pre-revocation ticket is rejected; post-revocation ticket is allowed
        assertThat(registry.isIssuedBeforeRevocation(studentId, courseId, FIXED_NOW.plusSeconds(60))).isTrue();
        assertThat(registry.isIssuedBeforeRevocation(studentId, courseId, revokedAt)).isTrue();
        assertThat(registry.isIssuedBeforeRevocation(studentId, courseId, revokedAt.plusSeconds(5))).isFalse();

        // Explicit re-grant clears revocation marker
        registry.clearRevocationMarker(studentId, courseId);
        assertThat(registry.isIssuedBeforeRevocation(studentId, courseId, FIXED_NOW.plusSeconds(60))).isFalse();
    }

    @Test
    @DisplayName("LRN-004: EnrollmentRevocationMediaListener revokes active MockVideoProvider sessions immediately")
    void listenerRevokesMockProviderSessionsImmediately() {
        ActiveMediaSessionRegistry registry = new ActiveMediaSessionRegistry((StringRedisTemplate) null, appProperties);
        VideoPlaybackService playbackService = new VideoPlaybackService(
                videoAssetRepository, mockProvider, appProperties, registry, FIXED_CLOCK);
        EnrollmentRevocationMediaListener listener = new EnrollmentRevocationMediaListener(registry, mockProvider);

        UUID teacherId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID lessonId = UUID.randomUUID();

        VideoAsset asset = VideoAsset.createPendingUpload(
                UUID.randomUUID(), teacherId, "mock", "mock-vid-lrn004", "درس الفيزياء", teacherId);
        asset.markReady(900);
        when(videoAssetRepository.findByIdAndTeacherId(asset.getId(), teacherId)).thenReturn(Optional.of(asset));

        MintedPlaybackResult minted = playbackService.mintSignedPlayback(
                new MintPlaybackRequest(asset.getId(), teacherId, lessonId, courseId, studentId.toString(), false));

        // Valid before revocation
        assertThat(mockProvider.verifyPlaybackUrl(minted.hlsUrl(), "mock-vid-lrn004", FIXED_NOW.plusSeconds(30))).isTrue();
        assertThat(registry.getLocalActiveSessionCount(studentId, courseId)).isEqualTo(1);

        // Fire REVOKED event
        listener.onEnrollmentStatusChanged(new EnrollmentStatusChangedEvent(
                UUID.randomUUID(),
                studentId,
                courseId,
                "فيزياء 3ث",
                teacherId,
                EnrollmentStatusChangedEvent.Action.REVOKED,
                EnrollmentStatus.ACTIVE,
                EnrollmentStatus.REVOKED,
                "مشاركة الحساب",
                teacherId,
                FIXED_NOW.plusSeconds(60)
        ));

        // Active session evicted & previously issued signed URL immediately fails provider verification!
        assertThat(registry.getLocalActiveSessionCount(studentId, courseId)).isZero();
        assertThat(mockProvider.verifyPlaybackUrl(minted.hlsUrl(), "mock-vid-lrn004", FIXED_NOW.plusSeconds(65))).isFalse();
    }

    @Test
    @DisplayName("LRN-004: BunnyStreamVideoProvider transparently reports providerSupportsSessionRevocation=false (stateless CDN edge tokens)")
    void bunnyProviderHonestlyReportsStatelessEdgeTokens() {
        MediaSessionRevocationResult res = bunnyProvider.revokeViewerSessions("student-1", List.of("bunny-guid-1"));
        assertThat(res.providerName()).isEqualTo("bunny");
        assertThat(res.providerSupportsSessionRevocation()).isFalse();
        assertThat(res.revokedSessionCount()).isZero();
        assertThat(res.note()).contains("stateless");
    }

    @Test
    @DisplayName("LRN-004: Signed playback URL lifetime is strictly clamped to enrollment.expiresAt (never outlives subscription)")
    void playbackTokenIsClampedToEnrollmentExpiry() {
        ActiveMediaSessionRegistry registry = new ActiveMediaSessionRegistry((StringRedisTemplate) null, appProperties);
        VideoPlaybackService bunnyPlaybackService = new VideoPlaybackService(
                videoAssetRepository, bunnyProvider, appProperties, registry, FIXED_CLOCK);

        UUID teacherId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID lessonId = UUID.randomUUID();

        VideoAsset asset = VideoAsset.createPendingUpload(
                UUID.randomUUID(), teacherId, "bunny", "bunny-guid-clamped", "درس 1", teacherId);
        asset.markReady(600);
        when(videoAssetRepository.findByIdAndTeacherId(asset.getId(), teacherId)).thenReturn(Optional.of(asset));

        // Enrollment expires in 10 minutes -> playback URL MUST be clamped to 10 minutes (600s), NOT 180 minutes!
        Instant soonExpiry = FIXED_NOW.plus(Duration.ofMinutes(10));
        MintedPlaybackResult clamped = bunnyPlaybackService.mintSignedPlayback(
                new MintPlaybackRequest(asset.getId(), teacherId, lessonId, courseId, studentId.toString(), false, soonExpiry));

        assertThat(clamped.expiresAt()).isEqualTo(soonExpiry);
        assertThat(clamped.ttlSeconds()).isEqualTo(600L);
        assertThat(bunnyProvider.verifyPlaybackUrl(clamped.hlsUrl(), "bunny-guid-clamped", FIXED_NOW.plus(Duration.ofMinutes(9)))).isTrue();
        assertThat(bunnyProvider.verifyPlaybackUrl(clamped.hlsUrl(), "bunny-guid-clamped", soonExpiry)).isFalse();

        // Already-expired enrollment is rejected immediately with 403 ENROLLMENT_REQUIRED
        assertThatThrownBy(() -> bunnyPlaybackService.mintSignedPlayback(
                new MintPlaybackRequest(asset.getId(), teacherId, lessonId, courseId, studentId.toString(), false, FIXED_NOW.minusSeconds(1))))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.ENROLLMENT_REQUIRED);
    }
}
