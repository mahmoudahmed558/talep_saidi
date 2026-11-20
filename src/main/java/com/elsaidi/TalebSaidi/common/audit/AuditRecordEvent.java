package com.elsaidi.TalebSaidi.common.audit;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Decoupled immutable application event published across modules when a security-sensitive or
 * administrative action occurs, persisted to append-only {@code audit_log} by the {@code audit} module.
 */
public record AuditRecordEvent(
        UUID actorId,
        String actorRole,
        String action,
        String entityType,
        String entityId,
        String clientIp,
        Map<String, Object> metadata,
        Instant occurredAt
) {
}
