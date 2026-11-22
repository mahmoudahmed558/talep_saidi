package com.elsaidi.TalebSaidi.notification.application;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.notification.api.MarkAllReadResponse;
import com.elsaidi.TalebSaidi.notification.api.NotificationItemView;
import com.elsaidi.TalebSaidi.notification.api.UnreadNotificationCountView;
import com.elsaidi.TalebSaidi.notification.domain.NotificationType;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Application service managing student and teacher notifications (REV-004, Specs pp. 20, 67-68, 105).
 * Enforces strict user tenant boundary and Anti-IDOR protections.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class NotificationService {

    private final NotificationRepository notificationRepository;

    public Page<NotificationItemView> findNotifications(UUID userId, Boolean unreadOnly, Pageable pageable) {
        return notificationRepository.findNotifications(userId, unreadOnly, pageable);
    }

    public UnreadNotificationCountView getUnreadCount(UUID userId) {
        long count = notificationRepository.countUnread(userId);
        return new UnreadNotificationCountView(count);
    }

    @Transactional
    public NotificationItemView markNotificationAsRead(UUID userId, Long notificationId) {
        var existing = notificationRepository.findByIdAndUserId(userId, notificationId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.NOTIFICATION_NOT_FOUND,
                        "Notification with id " + notificationId + " not found"
                ));

        if (!existing.read()) {
            notificationRepository.markAsRead(userId, notificationId, Instant.now());
            return notificationRepository.findByIdAndUserId(userId, notificationId).orElse(existing);
        }

        return existing;
    }

    @Transactional
    public MarkAllReadResponse markAllNotificationsAsRead(UUID userId) {
        int marked = notificationRepository.markAllAsRead(userId, Instant.now());
        return new MarkAllReadResponse(marked);
    }

    @Transactional
    public Long createNotification(
            UUID userId,
            NotificationType type,
            String title,
            String body,
            Map<String, Object> payload
    ) {
        return notificationRepository.createNotification(
                userId,
                type != null ? type.name() : NotificationType.SYSTEM_ANNOUNCEMENT.name(),
                title,
                body,
                payload,
                Instant.now()
        );
    }
}
