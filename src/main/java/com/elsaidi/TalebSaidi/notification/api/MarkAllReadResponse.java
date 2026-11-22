package com.elsaidi.TalebSaidi.notification.api;

/**
 * Result summary when mass-marking user notifications as read (REV-004).
 */
public record MarkAllReadResponse(
        int markedCount
) {}
