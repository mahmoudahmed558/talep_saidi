package com.elsaidi.TalebSaidi.review.infrastructure;

import com.elsaidi.TalebSaidi.review.api.ReviewInboxItemView;
import com.elsaidi.TalebSaidi.review.application.ReviewInboxRepository;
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
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * JDBC persistence adapter querying pending reviews across Courses, Lessons, Exams, and Paths (REV-002).
 */
@Repository
@RequiredArgsConstructor
public class JdbcReviewInboxRepository implements ReviewInboxRepository {

    private final NamedParameterJdbcTemplate namedJdbc;

    private static final String COURSES_QUERY = """
            SELECT
                'COURSE' AS entity_type,
                c.id AS entity_id,
                c.title AS title,
                c.status AS status,
                c.submitted_by AS submitted_by,
                u.full_name AS submitted_by_name,
                c.submitted_at AS submitted_at,
                c.review_note AS submission_note,
                NULL::uuid AS parent_id,
                NULL::text AS parent_title,
                c.updated_at AS updated_at
            FROM courses c
            LEFT JOIN users u ON u.id = c.submitted_by
            WHERE c.teacher_id = :teacherId AND c.status = 'PENDING_REVIEW'
            """;

    private static final String LESSONS_QUERY = """
            SELECT
                'LESSON' AS entity_type,
                l.id AS entity_id,
                l.title AS title,
                l.status AS status,
                l.submitted_by AS submitted_by,
                u.full_name AS submitted_by_name,
                l.submitted_at AS submitted_at,
                l.review_note AS submission_note,
                c.id AS parent_id,
                c.title AS parent_title,
                l.updated_at AS updated_at
            FROM lessons l
            JOIN courses c ON c.id = l.course_id
            LEFT JOIN users u ON u.id = l.submitted_by
            WHERE c.teacher_id = :teacherId AND l.status = 'PENDING_REVIEW' AND l.deleted_at IS NULL
            """;

    private static final String EXAMS_QUERY = """
            SELECT
                'EXAM' AS entity_type,
                e.id AS entity_id,
                e.title AS title,
                e.status AS status,
                e.created_by AS submitted_by,
                u.full_name AS submitted_by_name,
                e.updated_at AS submitted_at,
                e.review_note AS submission_note,
                e.course_id AS parent_id,
                c.title AS parent_title,
                e.updated_at AS updated_at
            FROM exams e
            LEFT JOIN courses c ON c.id = e.course_id
            LEFT JOIN users u ON u.id = e.created_by
            WHERE e.teacher_id = :teacherId AND e.status = 'PENDING_REVIEW'
            """;

    private static final String PATHS_QUERY = """
            SELECT
                'PATH' AS entity_type,
                p.id AS entity_id,
                p.title AS title,
                p.status AS status,
                NULL::uuid AS submitted_by,
                NULL::text AS submitted_by_name,
                p.updated_at AS submitted_at,
                NULL::text AS submission_note,
                NULL::uuid AS parent_id,
                NULL::text AS parent_title,
                p.updated_at AS updated_at
            FROM learning_paths p
            WHERE p.teacher_id = :teacherId AND p.status = 'PENDING_REVIEW'
            """;

    @Override
    public Page<ReviewInboxItemView> findPendingReviews(UUID teacherId, String entityType, Pageable pageable) {
        String unionQuery = buildUnionQuery(entityType);
        MapSqlParameterSource params = new MapSqlParameterSource().addValue("teacherId", teacherId);

        String countSql = "SELECT COUNT(*) FROM (" + unionQuery + ") AS pending_items";
        Long total = namedJdbc.queryForObject(countSql, params, Long.class);
        long totalElements = total != null ? total : 0L;

        if (totalElements == 0) {
            return new PageImpl<>(Collections.emptyList(), pageable, 0);
        }

        int pageSize = pageable.getPageSize() > 0 ? pageable.getPageSize() : 20;
        long offset = pageable.getOffset();

        String selectSql = "SELECT * FROM (" + unionQuery + ") AS pending_items "
                + "ORDER BY submitted_at DESC NULLS LAST, updated_at DESC "
                + "LIMIT :limit OFFSET :offset";

        params.addValue("limit", pageSize);
        params.addValue("offset", offset);

        List<ReviewInboxItemView> items = namedJdbc.query(selectSql, params, (rs, rowNum) -> mapRow(rs));
        return new PageImpl<>(items, pageable, totalElements);
    }

    @Override
    public long countPendingReviews(UUID teacherId) {
        String unionQuery = buildUnionQuery(null);
        MapSqlParameterSource params = new MapSqlParameterSource().addValue("teacherId", teacherId);
        String countSql = "SELECT COUNT(*) FROM (" + unionQuery + ") AS pending_items";
        Long total = namedJdbc.queryForObject(countSql, params, Long.class);
        return total != null ? total : 0L;
    }

    private String buildUnionQuery(String entityType) {
        if (entityType != null && !entityType.isBlank() && !entityType.equalsIgnoreCase("ALL")) {
            String normalized = entityType.trim().toUpperCase(Locale.ROOT);
            return switch (normalized) {
                case "COURSE" -> COURSES_QUERY;
                case "LESSON" -> LESSONS_QUERY;
                case "EXAM" -> EXAMS_QUERY;
                case "PATH" -> PATHS_QUERY;
                default -> COURSES_QUERY + " UNION ALL " + LESSONS_QUERY + " UNION ALL " + EXAMS_QUERY + " UNION ALL " + PATHS_QUERY;
            };
        }
        return COURSES_QUERY + " UNION ALL " + LESSONS_QUERY + " UNION ALL " + EXAMS_QUERY + " UNION ALL " + PATHS_QUERY;
    }

    private ReviewInboxItemView mapRow(ResultSet rs) throws SQLException {
        Timestamp subTs = rs.getTimestamp("submitted_at");
        Timestamp upTs = rs.getTimestamp("updated_at");

        return new ReviewInboxItemView(
                rs.getString("entity_type"),
                rs.getObject("entity_id", UUID.class),
                rs.getString("title"),
                rs.getString("status"),
                rs.getObject("submitted_by", UUID.class),
                rs.getString("submitted_by_name"),
                subTs != null ? subTs.toInstant() : null,
                rs.getString("submission_note"),
                rs.getObject("parent_id", UUID.class),
                rs.getString("parent_title"),
                upTs != null ? upTs.toInstant() : null
        );
    }
}
