package com.elsaidi.TalebSaidi.review.infrastructure;

import com.elsaidi.TalebSaidi.review.api.ContentReviewHistoryEntryView;
import com.elsaidi.TalebSaidi.review.application.ReviewHistoryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * JDBC persistence adapter querying chronological content review audit records and verifying tenant boundaries (REV-003).
 */
@Repository
@RequiredArgsConstructor
public class JdbcReviewHistoryRepository implements ReviewHistoryRepository {

    private final NamedParameterJdbcTemplate namedJdbc;

    private static final String HISTORY_QUERY = """
            SELECT
                cr.id,
                cr.entity_type,
                cr.entity_id,
                cr.action,
                cr.actor_id,
                u.full_name AS actor_name,
                cr.note,
                cr.created_at
            FROM content_reviews cr
            LEFT JOIN users u ON u.id = cr.actor_id
            WHERE cr.entity_type = :entityType AND cr.entity_id = :entityId
            ORDER BY cr.created_at ASC, cr.id ASC
            """;

    @Override
    public List<ContentReviewHistoryEntryView> findHistory(String entityType, UUID entityId) {
        String normalized = entityType != null ? entityType.trim().toUpperCase(Locale.ROOT) : "";
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("entityType", normalized)
                .addValue("entityId", entityId);

        return namedJdbc.query(HISTORY_QUERY, params, (rs, rowNum) -> mapRow(rs));
    }

    @Override
    public boolean verifyEntityOwnership(UUID teacherId, String entityType, UUID entityId) {
        if (teacherId == null || entityType == null || entityId == null) {
            return false;
        }

        String normalized = entityType.trim().toUpperCase(Locale.ROOT);
        String sql = switch (normalized) {
            case "COURSE" -> "SELECT COUNT(*) FROM courses WHERE id = :entityId AND teacher_id = :teacherId";
            case "LESSON" -> """
                    SELECT COUNT(*) FROM lessons l
                    JOIN courses c ON c.id = l.course_id
                    WHERE l.id = :entityId AND c.teacher_id = :teacherId
                    """;
            case "EXAM" -> "SELECT COUNT(*) FROM exams WHERE id = :entityId AND teacher_id = :teacherId";
            case "PATH" -> "SELECT COUNT(*) FROM learning_paths WHERE id = :entityId AND teacher_id = :teacherId";
            default -> null;
        };

        if (sql == null) {
            return false;
        }

        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("entityId", entityId)
                .addValue("teacherId", teacherId);

        Long count = namedJdbc.queryForObject(sql, params, Long.class);
        return count != null && count > 0L;
    }

    private ContentReviewHistoryEntryView mapRow(ResultSet rs) throws SQLException {
        Timestamp ts = rs.getTimestamp("created_at");
        return new ContentReviewHistoryEntryView(
                rs.getLong("id"),
                rs.getString("entity_type"),
                rs.getObject("entity_id", UUID.class),
                rs.getString("action"),
                rs.getObject("actor_id", UUID.class),
                rs.getString("actor_name"),
                rs.getString("note"),
                ts != null ? ts.toInstant() : null
        );
    }
}
