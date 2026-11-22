package com.elsaidi.TalebSaidi.notification.api;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Projected view of a single notification item for the authenticated user (REV-004).
 */
public record NotificationItemView(
        Long id,
        UUID userId,
        String type,
        String title,
        String body,
        Map<String, Object> payload,
        boolean read,
        Instant readAt,
        Instant createdAt
) {}
