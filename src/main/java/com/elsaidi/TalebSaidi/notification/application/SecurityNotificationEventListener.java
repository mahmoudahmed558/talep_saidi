package com.elsaidi.TalebSaidi.notification.application;

import com.elsaidi.TalebSaidi.identity.api.PasswordResetCompletedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Decoupled notification listener for security-sensitive identity events (ID-013).
 * Subscribes strictly to public event DTOs from {@code identity.api}.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SecurityNotificationEventListener {

    private final SecurityNotificationWriter notificationWriter;

    @EventListener
    public void onPasswordResetCompleted(PasswordResetCompletedEvent event) {
        notificationWriter.recordPasswordResetAlert(
                event.userId(),
                event.maskedPhone(),
                event.occurredAt(),
                event.revokedRefreshTokens(),
                event.revokedDevices(),
                event.clientIp()
        );
        log.info("NOTIFICATION_RECORDED type=SECURITY_PASSWORD_RESET userId={} phone={}",
                event.userId(), event.maskedPhone());
    }
}
