package com.elsaidi.TalebSaidi.notification.application;

import com.elsaidi.TalebSaidi.enrollment.api.EnrollmentStatusChangedEvent;

/**
 * Persistence abstraction for student enrollment lifecycle notifications stored in {@code notifications} (ENR-005).
 */
public interface EnrollmentNotificationWriter {

    void recordEnrollmentNotification(EnrollmentStatusChangedEvent event);
}
