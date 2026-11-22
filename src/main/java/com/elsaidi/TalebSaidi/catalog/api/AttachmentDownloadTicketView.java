package com.elsaidi.TalebSaidi.catalog.api;

import java.time.Instant;
import java.util.UUID;

/**
 * Short-lived signed download ticket granting temporary authorized access to a private lesson attachment (MED-008).
 * Signed with HMAC-SHA256, typically valid for ~5 minutes.
 */
public record AttachmentDownloadTicketView(
        UUID attachmentId,
        UUID lessonId,
        UUID courseId,
        String fileName,
        String contentType,
        long sizeBytes,
        String downloadUrl,
        Instant expiresAt,
        long ttlSeconds
) {
    @Override
    public String toString() {
        return "AttachmentDownloadTicketView{"
                + "attachmentId=" + attachmentId
                + ", lessonId=" + lessonId
                + ", courseId=" + courseId
                + ", fileName='" + fileName + '\''
                + ", contentType='" + contentType + '\''
                + ", sizeBytes=" + sizeBytes
                + ", downloadUrl='[REDACTED_SIGNED_URL]'"
                + ", expiresAt=" + expiresAt
                + ", ttlSeconds=" + ttlSeconds
                + '}';
    }
}
