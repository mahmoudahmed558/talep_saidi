package com.elsaidi.TalebSaidi.audit.application;

import com.elsaidi.TalebSaidi.audit.api.AuditLogEntryView;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

/**
 * Application service providing audited administrative inspection of immutable system activity (AUD-001).
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AuditLogQueryService {

    private final AuditLogQueryRepository auditLogQueryRepository;

    public Page<AuditLogEntryView> findAuditLogs(
            UUID actorId,
            String action,
            String entityType,
            String entityId,
            String correlationId,
            Instant from,
            Instant to,
            Pageable pageable
    ) {
        return auditLogQueryRepository.findAuditLogs(actorId, action, entityType, entityId, correlationId, from, to, pageable);
    }

    public AuditLogEntryView getAuditLogById(Long id) {
        return auditLogQueryRepository.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.AUDIT_LOG_NOT_FOUND, "Audit log record not found with id: " + id));
    }
}
