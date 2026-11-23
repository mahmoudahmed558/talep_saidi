package com.elsaidi.TalebSaidi.audit.application;

import com.elsaidi.TalebSaidi.audit.api.AuditLogEntryView;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Output port for querying audit log records with filtering and pagination (AUD-001).
 */
public interface AuditLogQueryRepository {

    Page<AuditLogEntryView> findAuditLogs(
            UUID actorId,
            String action,
            String entityType,
            String entityId,
            String correlationId,
            Instant from,
            Instant to,
            Pageable pageable
    );

    Optional<AuditLogEntryView> findById(Long id);
}
