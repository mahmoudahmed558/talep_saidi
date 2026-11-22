package com.elsaidi.TalebSaidi.audit.api;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Audit log entry projection for administrative compliance and security inspection (AUD-001).
 */
public record AuditLogEntryView(
        Long id,
        UUID actorId,
        String actorRole,
        String action,
        String entityType,
        String entityId,
        String ip,
        Map<String, Object> meta,
        Instant createdAt
) {}
