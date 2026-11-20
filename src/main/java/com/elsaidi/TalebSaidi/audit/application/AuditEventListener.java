package com.elsaidi.TalebSaidi.audit.application;

import com.elsaidi.TalebSaidi.common.audit.AuditRecordEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Subscribes to cross-module {@link AuditRecordEvent} broadcasts and writes immutable audit records
 * to {@code audit_log} without breaking module boundaries (TEN-005, TEN-007).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AuditEventListener {

    private final AuditLogWriter auditLogWriter;

    @EventListener
    public void onAuditRecord(AuditRecordEvent event) {
        auditLogWriter.write(event);
        log.info("AUDIT_LOG action={} entityType={} entityId={} actorId={} actorRole={}",
                event.action(), event.entityType(), event.entityId(), event.actorId(), event.actorRole());
    }
}
