package com.elsaidi.TalebSaidi.media.application;

import com.elsaidi.TalebSaidi.enrollment.api.EnrollmentStatusChangedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.Set;

/**
 * Decoupled media revocation listener reacting to enrollment lifecycle changes published by
 * {@code enrollment.api} (LRN-004).
 *
 * <p>On {@code REVOKED} or {@code SUSPENDED}:
 * <ol>
 *   <li>Invalidates active media session and enrollment access cache entries in Redis/memory.</li>
 *   <li>Records a course-level revocation cutoff timestamp preventing reuse of pre-issued tickets.</li>
 *   <li>Invokes {@link VideoProvider#revokeViewerSessions} when supported by the configured provider.</li>
 * </ol>
 * On {@code GRANTED} or {@code REACTIVATED}, clears stale revocation cache markers so newly authorized
 * students regain clean access.</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EnrollmentRevocationMediaListener {

    private final ActiveMediaSessionRegistry activeMediaSessionRegistry;
    private final VideoProvider videoProvider;

    @EventListener
    public void onEnrollmentStatusChanged(EnrollmentStatusChangedEvent event) {
        if (event == null || event.studentId() == null || event.courseId() == null || event.action() == null) {
            return;
        }

        switch (event.action()) {
            case REVOKED, SUSPENDED -> {
                Set<String> activeVideoIds = activeMediaSessionRegistry.revokeCourseAccess(
                        event.studentId(),
                        event.courseId(),
                        event.occurredAt());

                MediaSessionRevocationResult providerResult = videoProvider.revokeViewerSessions(
                        event.studentId().toString(),
                        activeVideoIds);

                log.info("MEDIA_EVENT=ENROLLMENT_ACCESS_REVOKED action={} studentId={} courseId={} activeVideosInvalidated={} provider={} providerSupportsRevocation={} providerRevokedCount={}",
                        event.action(),
                        event.studentId(),
                        event.courseId(),
                        activeVideoIds.size(),
                        providerResult.providerName(),
                        providerResult.providerSupportsSessionRevocation(),
                        providerResult.revokedSessionCount());
            }
            case GRANTED, REACTIVATED -> {
                activeMediaSessionRegistry.clearRevocationMarker(event.studentId(), event.courseId());
                log.info("MEDIA_EVENT=ENROLLMENT_ACCESS_RESTORED action={} studentId={} courseId={}",
                        event.action(), event.studentId(), event.courseId());
            }
            case EXPIRATION_UPDATED -> {
                // Expiration changes are evaluated live on every playback/attachment request
            }
        }
    }
}
