package com.elsaidi.TalebSaidi.audit.infrastructure;

import com.elsaidi.TalebSaidi.audit.api.AuditLogEntryView;
import com.elsaidi.TalebSaidi.audit.application.AuditLogQueryRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * PostgreSQL JDBC implementation for querying immutable audit records (AUD-001).
 */
@Repository
@RequiredArgsConstructor
public class JdbcAuditLogQueryRepository implements AuditLogQueryRepository {

    private final NamedParameterJdbcTemplate namedJdbc;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    public Page<AuditLogEntryView> findAuditLogs(
            UUID actorId,
            String action,
            String entityType,
            String entityId,
            String correlationId,
            Instant from,
            Instant to,
            Pageable pageable) {
        StringBuilder where = new StringBuilder(" WHERE 1=1 ");
        MapSqlParameterSource params = new MapSqlParameterSource();

        if (actorId != null) {
            where.append(" AND actor_id = :actorId ");
            params.addValue("actorId", actorId);
        }
        if (action != null && !action.isBlank()) {
            where.append(" AND action = :action ");
            params.addValue("action", action.trim());
        }
        if (entityType != null && !entityType.isBlank()) {
            where.append(" AND entity_type = :entityType ");
            params.addValue("entityType", entityType.trim());
        }
        if (entityId != null && !entityId.isBlank()) {
            where.append(" AND entity_id = :entityId ");
            params.addValue("entityId", entityId.trim());
        }
        if (correlationId != null && !correlationId.isBlank()) {
            where.append(" AND meta->>'correlationId' = :correlationId ");
            params.addValue("correlationId", correlationId.trim());
        }
        if (from != null) {
            where.append(" AND created_at >= :from ");
            params.addValue("from", Timestamp.from(from));
        }
        if (to != null) {
            where.append(" AND created_at <= :to ");
            params.addValue("to", Timestamp.from(to));
        }

        String countSql = "SELECT COUNT(*) FROM audit_log " + where;
        Long total = namedJdbc.queryForObject(countSql, params, Long.class);
        if (total == null || total == 0L) {
            return new PageImpl<>(List.of(), pageable, 0L);
        }

        String selectSql = "SELECT id, actor_id, actor_role, action, entity_type, entity_id, "
                + "host(ip) AS ip_str, meta, created_at FROM audit_log "
                + where
                + " ORDER BY created_at DESC, id DESC "
                + " LIMIT :limit OFFSET :offset ";

        params.addValue("limit", pageable.getPageSize());
        params.addValue("offset", pageable.getOffset());

        List<AuditLogEntryView> rows = namedJdbc.query(selectSql, params, (rs, rowNum) -> mapRow(rs));
        return new PageImpl<>(rows, pageable, total);
    }

    @Override
    public Optional<AuditLogEntryView> findById(Long id) {
        String sql = "SELECT id, actor_id, actor_role, action, entity_type, entity_id, "
                + "host(ip) AS ip_str, meta, created_at FROM audit_log WHERE id = :id";
        MapSqlParameterSource params = new MapSqlParameterSource().addValue("id", id);
        List<AuditLogEntryView> list = namedJdbc.query(sql, params, (rs, rowNum) -> mapRow(rs));
        return list.stream().findFirst();
    }

    private AuditLogEntryView mapRow(ResultSet rs) throws SQLException {
        String metaJson = rs.getString("meta");
        Map<String, Object> metaMap;
        if (metaJson != null && !metaJson.isBlank()) {
            try {
                metaMap = objectMapper.readValue(metaJson, new TypeReference<>() {});
            } catch (Exception e) {
                metaMap = Collections.emptyMap();
            }
        } else {
            metaMap = Collections.emptyMap();
        }

        Timestamp ts = rs.getTimestamp("created_at");
        return new AuditLogEntryView(
                rs.getLong("id"),
                rs.getObject("actor_id", UUID.class),
                rs.getString("actor_role"),
                rs.getString("action"),
                rs.getString("entity_type"),
                rs.getString("entity_id"),
                rs.getString("ip_str"),
                metaMap,
                ts != null ? ts.toInstant() : null
        );
    }
}
