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
            Map<String, Object> sanitized = sanitizeMetadata(metadata);
            return objectMapper.writeValueAsString(sanitized);
        } catch (JsonProcessingException ex) {
            return "{\"serializationError\":true}";
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> sanitizeMetadata(Map<String, Object> map) {
        Map<String, Object> clean = new java.util.LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : map.entrySet()) {
            String key = entry.getKey();
            Object value = entry.getValue();
            if (isSecretKey(key)) {
                clean.put(key, "[REDACTED]");
            } else if (value instanceof Map<?, ?> nestedMap) {
                clean.put(key, sanitizeMetadata((Map<String, Object>) nestedMap));
            } else if (value instanceof String str && isPhoneKey(key)) {
                clean.put(key, maskPhoneSafe(str));
            } else {
                clean.put(key, value);
            }
        }
        return clean;
    }

    private boolean isSecretKey(String key) {
        if (key == null) {
            return false;
        }
        String lower = key.toLowerCase(java.util.Locale.ROOT);
        return lower.contains("password")
                || lower.contains("token")
                || lower.contains("secret")
                || lower.contains("otp")
                || lower.contains("authorization")
                || lower.contains("credentials")
                || lower.contains("cvv");
    }

    private boolean isPhoneKey(String key) {
        if (key == null) {
            return false;
        }
        String lower = key.toLowerCase(java.util.Locale.ROOT);
        return lower.contains("phone") || lower.contains("mobile");
    }

    private static String maskPhoneSafe(String rawPhone) {
        if (rawPhone == null || rawPhone.isBlank()) {
            return "***";
        }
        String cleaned = rawPhone.replaceAll("[\\s\\-().]+", "");
        if (cleaned.length() >= 8) {
            int prefixLen = cleaned.startsWith("+") ? Math.min(5, cleaned.length() - 4) : Math.min(3, cleaned.length() - 4);
            int suffixLen = 4;
            int maskLen = cleaned.length() - prefixLen - suffixLen;
            return cleaned.substring(0, prefixLen) + "*".repeat(Math.max(maskLen, 3)) + cleaned.substring(cleaned.length() - suffixLen);
        }
        return "***";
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
