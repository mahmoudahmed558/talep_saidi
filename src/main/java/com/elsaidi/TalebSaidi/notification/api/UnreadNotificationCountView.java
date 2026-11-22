package com.elsaidi.TalebSaidi.notification.api;

/**
 * Representation of the unread notification count for badge rendering (REV-004).
 */
public record UnreadNotificationCountView(
        long unreadCount
) {}
