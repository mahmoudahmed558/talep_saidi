package com.elsaidi.TalebSaidi.audit.application;

import com.elsaidi.TalebSaidi.common.audit.AuditRecordEvent;

/**
 * Output port for persisting immutable records into PostgreSQL {@code audit_log} (V005__platform.sql).
 */
public interface AuditLogWriter {

    void write(AuditRecordEvent event);
}
