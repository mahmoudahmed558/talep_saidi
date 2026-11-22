package com.elsaidi.TalebSaidi.notification.application;

import com.elsaidi.TalebSaidi.enrollment.api.EnrollmentStatusChangedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Decoupled notification listener for student enrollment lifecycle actions (ENR-005).
 * Subscribes strictly to public event DTOs from {@code enrollment.api}.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EnrollmentNotificationEventListener {

    private final EnrollmentNotificationWriter notificationWriter;

    @EventListener
    public void onEnrollmentStatusChanged(EnrollmentStatusChangedEvent event) {
        notificationWriter.recordEnrollmentNotification(event);
        log.info("NOTIFICATION_RECORDED type=ENROLLMENT_{} studentId={} courseId={} enrollmentId={}",
                event.action(), event.studentId(), event.courseId(), event.enrollmentId());
    }
}
