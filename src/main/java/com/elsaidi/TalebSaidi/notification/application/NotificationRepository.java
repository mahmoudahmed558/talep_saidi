package com.elsaidi.TalebSaidi.notification.application;

import com.elsaidi.TalebSaidi.notification.api.NotificationItemView;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Output port for user notifications persistence and querying (REV-004).
 */
public interface NotificationRepository {

    Page<NotificationItemView> findNotifications(UUID userId, Boolean unreadOnly, Pageable pageable);

    long countUnread(UUID userId);

    boolean markAsRead(UUID userId, Long notificationId, Instant readAt);

    int markAllAsRead(UUID userId, Instant readAt);

    Optional<NotificationItemView> findByIdAndUserId(UUID userId, Long notificationId);

    Long createNotification(UUID userId, String type, String title, String body, Map<String, Object> payload, Instant createdAt);
}
