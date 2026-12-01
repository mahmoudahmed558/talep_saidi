package com.elsaidi.TalebSaidi.teacherspace.infrastructure;

import com.elsaidi.TalebSaidi.teacherspace.api.PublicTeacherDirectoryItemView;
import com.elsaidi.TalebSaidi.teacherspace.application.PublicTeacherDirectoryQueryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * Bounded read-only JDBC adapter for the public teachers directory.
 * Computes published courses count in a single grouped subquery (zero N+1)
 * and strictly filters to {@code ACTIVE} teacher spaces.
 */
@Repository
@RequiredArgsConstructor
public class JdbcPublicTeacherDirectoryQueryRepository implements PublicTeacherDirectoryQueryRepository {

    private final NamedParameterJdbcTemplate namedJdbc;

    private static final String WHERE_ACTIVE_AND_FILTERS = """
            WHERE tp.status = 'ACTIVE'
              AND (:subjectPattern IS NULL OR LOWER(tp.subject) LIKE :subjectPattern)
              AND (
                  :queryPattern IS NULL
                  OR LOWER(tp.display_name) LIKE :queryPattern
                  OR LOWER(tp.slug) LIKE :queryPattern
                  OR LOWER(tp.subject) LIKE :queryPattern
                  OR LOWER(COALESCE(tp.bio, '')) LIKE :queryPattern
              )
            """;

    @Override
    public Page<PublicTeacherDirectoryItemView> searchActiveTeachers(String subject, String query, Pageable pageable) {
        String subjectPattern = (subject != null && !subject.isBlank())
                ? "%" + subject.trim().toLowerCase(Locale.ROOT) + "%"
                : null;
        String queryPattern = (query != null && !query.isBlank())
                ? "%" + query.trim().toLowerCase(Locale.ROOT) + "%"
                : null;

        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("subjectPattern", subjectPattern, Types.VARCHAR)
                .addValue("queryPattern", queryPattern, Types.VARCHAR);

        String countSql = "SELECT COUNT(*) FROM teacher_profiles tp " + WHERE_ACTIVE_AND_FILTERS;
        Long total = namedJdbc.queryForObject(countSql, params, Long.class);
        long totalElements = total != null ? total : 0L;

        if (totalElements == 0L) {
            return new PageImpl<>(Collections.emptyList(), pageable, 0L);
        }

        int limit = pageable.getPageSize() > 0 ? pageable.getPageSize() : 20;
        long offset = pageable.getOffset();
        params.addValue("limit", limit);
        params.addValue("offset", offset);

        String selectSql = """
                SELECT
                    tp.user_id AS teacher_id,
                    tp.display_name AS display_name,
                    tp.slug AS slug,
                    tp.subject AS subject,
                    tp.bio AS bio,
                    u.avatar_key AS avatar_key,
                    COALESCE(pc.published_count, 0) AS published_courses_count
                FROM teacher_profiles tp
                JOIN users u ON u.id = tp.user_id
                LEFT JOIN (
                    SELECT c.teacher_id, COUNT(*) AS published_count
                    FROM courses c
                    WHERE c.status = 'PUBLISHED'
                    GROUP BY c.teacher_id
                ) pc ON pc.teacher_id = tp.user_id
                """
                + WHERE_ACTIVE_AND_FILTERS
                + """
                ORDER BY COALESCE(pc.published_count, 0) DESC, tp.created_at DESC, tp.user_id ASC
                LIMIT :limit OFFSET :offset
                """;

        List<PublicTeacherDirectoryItemView> items = namedJdbc.query(selectSql, params, this::mapRow);
        return new PageImpl<>(items, pageable, totalElements);
    }

    @Override
    public Optional<PublicTeacherDirectoryItemView> findActiveTeacherBySlug(String normalizedSlug) {
        String sql = """
                SELECT
                    tp.user_id AS teacher_id,
                    tp.display_name AS display_name,
                    tp.slug AS slug,
                    tp.subject AS subject,
                    tp.bio AS bio,
                    u.avatar_key AS avatar_key,
                    (
                        SELECT COUNT(*)
                        FROM courses c
                        WHERE c.teacher_id = tp.user_id
                          AND c.status = 'PUBLISHED'
                    ) AS published_courses_count
                FROM teacher_profiles tp
                JOIN users u ON u.id = tp.user_id
                WHERE tp.slug = :slug
                  AND tp.status = 'ACTIVE'
                """;
        List<PublicTeacherDirectoryItemView> rows = namedJdbc.query(
                sql,
                new MapSqlParameterSource("slug", normalizedSlug),
                this::mapRow
        );
        return rows.stream().findFirst();
    }

    private PublicTeacherDirectoryItemView mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new PublicTeacherDirectoryItemView(
                rs.getObject("teacher_id", UUID.class),
                rs.getString("display_name"),
                rs.getString("slug"),
                rs.getString("subject"),
                rs.getString("bio"),
                rs.getLong("published_courses_count"),
                rs.getString("avatar_key")
        );
    }
}
