package com.elsaidi.TalebSaidi.audit.infrastructure;

import com.elsaidi.TalebSaidi.audit.application.AuditLogWriter;
import com.elsaidi.TalebSaidi.common.audit.AuditRecordEvent;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.net.InetAddress;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.Map;

/**
 * Append-only PostgreSQL JDBC writer for {@code audit_log} (V005__platform.sql).
 * Validates optional client IP literals before casting to PostgreSQL {@code INET}.
 */
@Repository
@RequiredArgsConstructor
public class JdbcAuditLogWriter implements AuditLogWriter {

    private static final String INSERT_SQL = """
            INSERT INTO audit_log (actor_id, actor_role, action, entity_type, entity_id, ip, meta, created_at)
            VALUES (?, ?, ?, ?, ?, CAST(? AS inet), CAST(? AS jsonb), ?)
            """;

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    public void write(AuditRecordEvent event) {
        String validIp = sanitizeIpForPostgresInet(event.clientIp());
        String metaJson = serializeMetadata(event.metadata());
        Timestamp occurredAt = Timestamp.from(event.occurredAt() != null ? event.occurredAt() : Instant.now());

        jdbcTemplate.update(con -> {
            var ps = con.prepareStatement(INSERT_SQL);
            if (event.actorId() != null) {
                ps.setObject(1, event.actorId());
            } else {
                ps.setNull(1, Types.OTHER);
            }
            ps.setString(2, truncate(event.actorRole(), 20));
            ps.setString(3, truncate(event.action(), 60));
            ps.setString(4, truncate(event.entityType(), 40));
            ps.setString(5, truncate(event.entityId(), 64));
            if (validIp != null) {
                ps.setString(6, validIp);
            } else {
                ps.setNull(6, Types.VARCHAR);
            }
            ps.setString(7, metaJson);
            ps.setTimestamp(8, occurredAt);
            return ps;
        });
    }

    private String serializeMetadata(Map<String, Object> metadata) {
        if (metadata == null || metadata.isEmpty()) {
            return "{}";
        }
        try {
            return objectMapper.writeValueAsString(metadata);
        } catch (JsonProcessingException ex) {
            return "{\"serializationError\":true}";
        }
    }

    private String sanitizeIpForPostgresInet(String rawIp) {
        if (rawIp == null || rawIp.isBlank()) {
            return null;
        }
        String candidate = rawIp.trim();
        try {
            InetAddress.getByName(candidate);
            return candidate;
        } catch (Exception ex) {
            return null;
        }
    }

    private String truncate(String val, int maxLen) {
        if (val == null || val.length() <= maxLen) {
            return val;
        }
        return val.substring(0, maxLen);
    }
}
