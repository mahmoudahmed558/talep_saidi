package com.elsaidi.TalebSaidi.teacherspace.infrastructure;

import com.elsaidi.TalebSaidi.teacherspace.api.TeacherDashboardView.PendingReviewPreviewItem;
import com.elsaidi.TalebSaidi.teacherspace.api.TeacherDashboardView.RecentCourseCard;
import com.elsaidi.TalebSaidi.teacherspace.api.TeacherDashboardView.WorkspaceCounts;
import com.elsaidi.TalebSaidi.teacherspace.application.TeacherDashboardQueryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Bounded JDBC query adapter for TEN-008 («ديوان الأستاذ»).
 * Every query is strictly scoped by {@code teacher_id = :teacherId} using existing composite indexes.
 */
@Repository
@RequiredArgsConstructor
public class JdbcTeacherDashboardQueryRepository implements TeacherDashboardQueryRepository {

    private final NamedParameterJdbcTemplate namedJdbc;

    @Override
    public WorkspaceCounts fetchWorkspaceCounts(UUID teacherId) {
        String sql = """
                SELECT
                    (SELECT COUNT(*) FROM courses c WHERE c.teacher_id = :teacherId) AS total_courses,
                    (SELECT COUNT(*) FROM courses c WHERE c.teacher_id = :teacherId AND c.status = 'PUBLISHED') AS published_courses,
                    (SELECT COUNT(*) FROM courses c WHERE c.teacher_id = :teacherId AND c.status = 'DRAFT') AS draft_courses,
                    (SELECT COUNT(*) FROM courses c WHERE c.teacher_id = :teacherId AND c.status = 'PENDING_REVIEW') AS pending_review_courses,
                    (SELECT COUNT(*)
                     FROM lessons l
                     JOIN courses c ON c.id = l.course_id
                     WHERE c.teacher_id = :teacherId AND l.status = 'PUBLISHED' AND l.deleted_at IS NULL) AS published_lessons,
                    (SELECT COUNT(*)
                     FROM lessons l
                     JOIN courses c ON c.id = l.course_id
                     WHERE c.teacher_id = :teacherId AND l.status = 'PENDING_REVIEW' AND l.deleted_at IS NULL) AS pending_review_lessons,
                    (SELECT COUNT(*) FROM exams ex WHERE ex.teacher_id = :teacherId AND ex.status = 'PUBLISHED') AS published_assessments,
                    (SELECT COUNT(*) FROM exams ex WHERE ex.teacher_id = :teacherId AND ex.status = 'PENDING_REVIEW') AS pending_review_assessments,
                    (SELECT COUNT(*) FROM learning_paths lp WHERE lp.teacher_id = :teacherId AND lp.status = 'PENDING_REVIEW') AS pending_review_paths,
                    (SELECT COUNT(DISTINCT e.student_id)
                     FROM enrollments e
                     JOIN courses c ON c.id = e.course_id
                     JOIN users u ON u.id = e.student_id
                     WHERE c.teacher_id = :teacherId
                       AND e.status = 'ACTIVE'
                       AND u.status = 'ACTIVE') AS active_students,
                    (SELECT COUNT(*)
                     FROM exam_attempts ea
                     JOIN exams ex ON ex.id = ea.exam_id
                     WHERE ex.teacher_id = :teacherId AND ea.status = 'PENDING_MANUAL') AS pending_manual_grading,
                    (SELECT COUNT(*)
                     FROM teacher_staff ts
                     WHERE ts.teacher_id = :teacherId AND ts.status = 'ACTIVE') AS active_staff
                """;

        return namedJdbc.queryForObject(
                sql,
                new MapSqlParameterSource("teacherId", teacherId),
                (rs, rowNum) -> {
                    long pendingCourses = rs.getLong("pending_review_courses");
                    long pendingLessons = rs.getLong("pending_review_lessons");
                    long pendingExams = rs.getLong("pending_review_assessments");
                    long pendingPaths = rs.getLong("pending_review_paths");
                    return new WorkspaceCounts(
                            rs.getLong("total_courses"),
                            rs.getLong("published_courses"),
                            rs.getLong("draft_courses"),
                            pendingCourses,
                            rs.getLong("published_lessons"),
                            pendingLessons,
                            rs.getLong("published_assessments"),
                            pendingExams,
                            pendingCourses + pendingLessons + pendingExams + pendingPaths,
                            rs.getLong("active_students"),
                            rs.getLong("pending_manual_grading"),
                            rs.getLong("active_staff")
                    );
                }
        );
    }

    @Override
    public List<RecentCourseCard> fetchRecentCourses(UUID teacherId, int limit) {
        String sql = """
                SELECT
                    c.id AS course_id,
                    c.title AS title,
                    c.slug AS slug,
                    c.grade_level AS grade_level,
                    c.status AS status,
                    c.price_minor AS price_minor,
                    c.updated_at AS updated_at
                FROM courses c
                WHERE c.teacher_id = :teacherId
                ORDER BY c.updated_at DESC
                LIMIT :limit
                """;
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("teacherId", teacherId)
                .addValue("limit", limit);
        return namedJdbc.query(sql, params, (rs, rowNum) -> new RecentCourseCard(
                rs.getObject("course_id", UUID.class),
                rs.getString("title"),
                rs.getString("slug"),
                rs.getString("grade_level"),
                rs.getString("status"),
                rs.getInt("price_minor"),
                toInstant(rs.getTimestamp("updated_at"))
        ));
    }

    @Override
    public List<PendingReviewPreviewItem> fetchRecentPendingReviews(UUID teacherId, int limit) {
        String sql = """
                SELECT * FROM (
                    SELECT
                        'COURSE' AS entity_type,
                        c.id AS entity_id,
                        c.title AS title,
                        c.submitted_by AS submitted_by,
                        u.full_name AS submitted_by_name,
                        COALESCE(c.submitted_at, c.updated_at) AS submitted_at,
                        NULL::uuid AS parent_id,
                        NULL::text AS parent_title
                    FROM courses c
                    LEFT JOIN users u ON u.id = c.submitted_by
                    WHERE c.teacher_id = :teacherId AND c.status = 'PENDING_REVIEW'

                    UNION ALL

                    SELECT
                        'LESSON' AS entity_type,
                        l.id AS entity_id,
                        l.title AS title,
                        l.submitted_by AS submitted_by,
                        u.full_name AS submitted_by_name,
                        COALESCE(l.submitted_at, l.updated_at) AS submitted_at,
                        c.id AS parent_id,
                        c.title AS parent_title
                    FROM lessons l
                    JOIN courses c ON c.id = l.course_id
                    LEFT JOIN users u ON u.id = l.submitted_by
                    WHERE c.teacher_id = :teacherId AND l.status = 'PENDING_REVIEW' AND l.deleted_at IS NULL

                    UNION ALL

                    SELECT
                        'EXAM' AS entity_type,
                        ex.id AS entity_id,
                        ex.title AS title,
                        ex.created_by AS submitted_by,
                        u.full_name AS submitted_by_name,
                        ex.updated_at AS submitted_at,
                        ex.course_id AS parent_id,
                        c.title AS parent_title
                    FROM exams ex
                    LEFT JOIN courses c ON c.id = ex.course_id
                    LEFT JOIN users u ON u.id = ex.created_by
                    WHERE ex.teacher_id = :teacherId AND ex.status = 'PENDING_REVIEW'

                    UNION ALL

                    SELECT
                        'PATH' AS entity_type,
                        p.id AS entity_id,
                        p.title AS title,
                        p.created_by AS submitted_by,
                        u.full_name AS submitted_by_name,
                        p.updated_at AS submitted_at,
                        NULL::uuid AS parent_id,
                        NULL::text AS parent_title
                    FROM learning_paths p
                    LEFT JOIN users u ON u.id = p.created_by
                    WHERE p.teacher_id = :teacherId AND p.status = 'PENDING_REVIEW'
                ) AS pending_queue
                ORDER BY submitted_at DESC NULLS LAST
                LIMIT :limit
                """;

        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("teacherId", teacherId)
                .addValue("limit", limit);

        return namedJdbc.query(sql, params, (rs, rowNum) -> new PendingReviewPreviewItem(
                rs.getString("entity_type"),
                rs.getObject("entity_id", UUID.class),
                rs.getString("title"),
                rs.getObject("submitted_by", UUID.class),
                rs.getString("submitted_by_name"),
                toInstant(rs.getTimestamp("submitted_at")),
                rs.getObject("parent_id", UUID.class),
                rs.getString("parent_title")
        ));
    }

    @Override
    public long countUnreadNotificationsForUser(UUID userId) {
        String sql = "SELECT COUNT(*) FROM notifications WHERE user_id = :userId AND read_at IS NULL";
        Long val = namedJdbc.queryForObject(sql, new MapSqlParameterSource("userId", userId), Long.class);
        return val != null ? val : 0L;
    }

    private static Instant toInstant(Timestamp ts) {
        return ts != null ? ts.toInstant() : null;
    }
}
