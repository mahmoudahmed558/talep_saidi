package com.elsaidi.TalebSaidi.notification.application;

import java.time.Instant;
import java.util.UUID;

/**
 * Persistence port for writing security notifications into the {@code notifications} table (V005).
 */
public interface SecurityNotificationWriter {

    void recordPasswordResetAlert(
            UUID userId,
            String maskedPhone,
            Instant occurredAt,
            int revokedRefreshTokens,
            int revokedDevices,
            String clientIp);
}
