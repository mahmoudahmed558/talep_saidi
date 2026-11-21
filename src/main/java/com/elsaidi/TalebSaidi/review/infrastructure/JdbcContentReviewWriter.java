package com.elsaidi.TalebSaidi.review.infrastructure;

import com.elsaidi.TalebSaidi.common.audit.ContentReviewEvent;
import com.elsaidi.TalebSaidi.review.application.ContentReviewWriter;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;

/**
 * Append-only PostgreSQL JDBC writer for {@code content_reviews} (V005__platform.sql, CAT-006).
 */
@Repository
@RequiredArgsConstructor
public class JdbcContentReviewWriter implements ContentReviewWriter {

    private static final String INSERT_SQL = """
            INSERT INTO content_reviews (entity_type, entity_id, action, actor_id, note, created_at)
            VALUES (?, ?, ?, ?, ?, ?)
            """;

    private final JdbcTemplate jdbcTemplate;

    @Override
    public void write(ContentReviewEvent event) {
        Timestamp createdAt = Timestamp.from(event.occurredAt() != null ? event.occurredAt() : Instant.now());

        jdbcTemplate.update(con -> {
            var ps = con.prepareStatement(INSERT_SQL);
            ps.setString(1, event.entityType());
            ps.setObject(2, event.entityId());
            ps.setString(3, event.action());
            ps.setObject(4, event.actorId());
            if (event.note() != null && !event.note().isBlank()) {
                ps.setString(5, event.note().trim());
            } else {
                ps.setNull(5, Types.VARCHAR);
            }
            ps.setTimestamp(6, createdAt);
            return ps;
        });
    }
}
