package com.elsaidi.TalebSaidi.grading.infrastructure;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * PostgreSQL 18 JDBC persistence adapter for manual essay grading (GRD-001, GRD-002, GRD-003).
 *
 * <p>Operates directly on {@code exam_attempts}, {@code attempt_answers}, {@code exams}, and
 * {@code exam_questions} inside the {@code grading} module without importing internal repositories
 * or JPA entities from {@code assessment}, preserving Modular Monolith boundaries while leveraging
 * PostgreSQL partial indexes ({@code ix_attempt_grading}, {@code ix_answers_ungraded}) and
 * row-level locking ({@code FOR UPDATE OF a}).</p>
 */
@Repository
public class JdbcManualGradingRepository {

    private final JdbcTemplate jdbcTemplate;
    private final NamedParameterJdbcTemplate namedJdbc;

    public JdbcManualGradingRepository(JdbcTemplate jdbcTemplate, NamedParameterJdbcTemplate namedJdbc) {
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate, "jdbcTemplate must not be null");
        this.namedJdbc = Objects.requireNonNull(namedJdbc, "namedJdbc must not be null");
    }

    /**
     * Queries {@code PENDING_MANUAL} attempts scoped strictly to {@code teacherId}, with optional
     * filters by {@code examId}, {@code courseId}, {@code studentId}, and/or matched student IDs
     * from scoped search (GRD-001).
     */
    public Page<PendingAttemptRow> findPendingManualAttempts(
            UUID teacherId,
            UUID examId,
            UUID courseId,
            UUID studentId,
            Collection<UUID> matchedStudentIds,
            Pageable pageable) {
        Objects.requireNonNull(teacherId, "teacherId must not be null");
        Objects.requireNonNull(pageable, "pageable must not be null");

        StringBuilder where = new StringBuilder(" WHERE e.teacher_id = :teacherId AND a.status = 'PENDING_MANUAL' ");
        MapSqlParameterSource params = new MapSqlParameterSource().addValue("teacherId", teacherId);

        if (examId != null) {
            where.append(" AND a.exam_id = :examId ");
            params.addValue("examId", examId);
        }
        if (courseId != null) {
            where.append(" AND e.course_id = :courseId ");
            params.addValue("courseId", courseId);
        }
        if (studentId != null) {
            where.append(" AND a.student_id = :studentId ");
            params.addValue("studentId", studentId);
        }
        if (matchedStudentIds != null) {
            if (matchedStudentIds.isEmpty()) {
                return Page.empty(pageable);
            }
            where.append(" AND a.student_id IN (:matchedStudentIds) ");
            params.addValue("matchedStudentIds", matchedStudentIds);
        }

        String countSql = """
                SELECT COUNT(*)
                FROM exam_attempts a
                JOIN exams e ON e.id = a.exam_id
                """ + where;

        Long totalObj = namedJdbc.queryForObject(countSql, params, Long.class);
        long total = totalObj != null ? totalObj : 0L;
        if (total == 0L) {
            return new PageImpl<>(List.of(), pageable, 0L);
        }

        String selectSql = """
                SELECT a.id AS attempt_id,
                       a.exam_id,
                       e.course_id,
                       e.teacher_id,
                       e.kind AS exam_kind,
                       e.title AS exam_title,
                       e.total_marks,
                       a.student_id,
                       a.attempt_no,
                       a.status,
                       a.submit_reason,
                       a.submitted_at,
                       a.auto_score,
                       a.manual_score,
                       a.final_score,
                       a.version,
                       (SELECT COUNT(*)
                        FROM exam_questions eq
                        WHERE eq.exam_id = a.exam_id AND eq.type = 'ESSAY') AS total_essay_count,
                       (SELECT COUNT(*)
                        FROM exam_questions eq
                        JOIN attempt_answers aa
                          ON aa.exam_question_id = eq.id AND aa.attempt_id = a.id
                        WHERE eq.exam_id = a.exam_id
                          AND eq.type = 'ESSAY'
                          AND aa.score IS NOT NULL) AS graded_essay_count
                FROM exam_attempts a
                JOIN exams e ON e.id = a.exam_id
                """ + where + """
                ORDER BY a.submitted_at ASC NULLS LAST, a.id ASC
                LIMIT :limit OFFSET :offset
                """;

        params.addValue("limit", pageable.getPageSize());
        params.addValue("offset", pageable.getOffset());

        List<PendingAttemptRow> rows = namedJdbc.query(selectSql, params, (rs, rowNum) -> mapPendingRow(rs));
        return new PageImpl<>(rows, pageable, total);
    }

    /**
     * Checks whether {@code examId} exists inside {@code teacherId}'s space (anti-IDOR filter guard).
     */
    public boolean isExamOwnedByTeacher(UUID teacherId, UUID examId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM exams WHERE id = ? AND teacher_id = ?",
                Integer.class,
                examId,
                teacherId
        );
        return count != null && count > 0;
    }

    /**
     * Returns distinct student IDs having {@code PENDING_MANUAL} attempts inside {@code teacherId}'s space
     * (used to scope name/phone filtering strictly within the teacher's own students).
     */
    public List<UUID> findDistinctPendingStudentIdsForTeacher(UUID teacherId, UUID examId, UUID courseId) {
        StringBuilder sql = new StringBuilder("""
                SELECT DISTINCT a.student_id
                FROM exam_attempts a
                JOIN exams e ON e.id = a.exam_id
                WHERE e.teacher_id = :teacherId
                  AND a.status = 'PENDING_MANUAL'
                """);
        MapSqlParameterSource params = new MapSqlParameterSource().addValue("teacherId", teacherId);
        if (examId != null) {
            sql.append(" AND a.exam_id = :examId ");
            params.addValue("examId", examId);
        }
        if (courseId != null) {
            sql.append(" AND e.course_id = :courseId ");
            params.addValue("courseId", courseId);
        }
        return namedJdbc.query(sql.toString(), params, (rs, rowNum) -> rs.getObject("student_id", UUID.class));
    }

    /**
     * Loads a single attempt header strictly scoped to {@code teacherId} (read-only).
     */
    public Optional<AttemptHeaderRow> findAttemptForTeacher(UUID teacherId, UUID attemptId) {
        return queryAttemptHeader(teacherId, attemptId, false);
    }

    /**
     * Loads and acquires a row-level PostgreSQL lock ({@code FOR UPDATE OF a}) on an attempt
     * strictly scoped to {@code teacherId} to prevent concurrent grading race conditions (GRD-002, GRD-003).
     */
    public Optional<AttemptHeaderRow> lockAttemptForTeacher(UUID teacherId, UUID attemptId) {
        return queryAttemptHeader(teacherId, attemptId, true);
    }

    /**
     * Loads all frozen questions for the attempt's exam left-joined with the student's structured answers.
     */
    public List<AttemptQuestionAnswerRow> findAttemptQuestionsAndAnswers(UUID attemptId) {
        String sql = """
                SELECT eq.id AS exam_question_id,
                       eq.type,
                       eq.text,
                       eq.image_key,
                       eq.marks,
                       eq.explanation,
                       eq.sort_order,
                       aa.id AS attempt_answer_id,
                       aa.answer_text,
                       aa.answer_image_key,
                       aa.is_correct,
                       aa.score,
                       aa.graded_by,
                       aa.graded_at,
                       aa.feedback
                FROM exam_attempts a
                JOIN exam_questions eq ON eq.exam_id = a.exam_id
                LEFT JOIN attempt_answers aa
                  ON aa.attempt_id = a.id AND aa.exam_question_id = eq.id
                WHERE a.id = ?
                ORDER BY eq.sort_order ASC, eq.id ASC
                """;

        return jdbcTemplate.query(sql, (rs, rowNum) -> new AttemptQuestionAnswerRow(
                rs.getLong("exam_question_id"),
                rs.getString("type"),
                rs.getString("text"),
                rs.getString("image_key"),
                rs.getBigDecimal("marks"),
                rs.getString("explanation"),
                rs.getInt("sort_order"),
                rs.getObject("attempt_answer_id") != null ? rs.getLong("attempt_answer_id") : null,
                rs.getString("answer_text"),
                rs.getString("answer_image_key"),
                rs.getObject("is_correct") != null ? rs.getBoolean("is_correct") : null,
                rs.getBigDecimal("score"),
                rs.getObject("graded_by", UUID.class),
                toInstant(rs.getTimestamp("graded_at")),
                rs.getString("feedback")
        ), attemptId);
    }

    /**
     * Persists a manual essay grade and optional feedback onto {@code attempt_answers}.
     */
    public void saveEssayAnswerGrade(
            UUID attemptId,
            Long examQuestionId,
            Long existingAttemptAnswerId,
            BigDecimal score,
            boolean isCorrect,
            UUID gradedBy,
            Instant gradedAt,
            String feedback) {
        Timestamp gradedAtTs = Timestamp.from(gradedAt);
        if (existingAttemptAnswerId != null) {
            jdbcTemplate.update(
                    """
                    UPDATE attempt_answers
                    SET score = ?,
                        is_correct = ?,
                        graded_by = ?,
                        graded_at = ?,
                        feedback = ?
                    WHERE id = ?
                    """,
                    score,
                    isCorrect,
                    gradedBy,
                    gradedAtTs,
                    feedback,
                    existingAttemptAnswerId
            );
        } else {
            jdbcTemplate.update(
                    """
                    INSERT INTO attempt_answers
                        (attempt_id, exam_question_id, selected_option_ids, is_correct, score, graded_by, graded_at, feedback)
                    VALUES (?, ?, '{}', ?, ?, ?, ?, ?)
                    ON CONFLICT (attempt_id, exam_question_id)
                    DO UPDATE SET
                        is_correct = EXCLUDED.is_correct,
                        score = EXCLUDED.score,
                        graded_by = EXCLUDED.graded_by,
                        graded_at = EXCLUDED.graded_at,
                        feedback = EXCLUDED.feedback
                    """,
                    attemptId,
                    examQuestionId,
                    isCorrect,
                    score,
                    gradedBy,
                    gradedAtTs,
                    feedback
            );
        }
    }

    /**
     * Atomically updates {@code manual_score}, {@code final_score}, {@code status}, and increments
     * {@code version} (score version) on {@code exam_attempts}, returning the new version.
     */
    public long updateAttemptScoresAndStatus(
            UUID attemptId,
            BigDecimal manualScore,
            BigDecimal finalScore,
            String status) {
        Long newVersion = jdbcTemplate.queryForObject(
                """
                UPDATE exam_attempts
                SET manual_score = ?,
                    final_score = ?,
                    status = ?,
                    version = version + 1
                WHERE id = ?
                RETURNING version
                """,
                Long.class,
                manualScore,
                finalScore,
                status,
                attemptId
        );
        return newVersion != null ? newVersion : 0L;
    }

    private Optional<AttemptHeaderRow> queryAttemptHeader(UUID teacherId, UUID attemptId, boolean forUpdate) {
        String sql = """
                SELECT a.id AS attempt_id,
                       a.exam_id,
                       e.course_id,
                       e.teacher_id,
                       e.kind AS exam_kind,
                       e.title AS exam_title,
                       e.total_marks,
                       a.student_id,
                       a.attempt_no,
                       a.status,
                       a.submit_reason,
                       a.started_at,
                       a.submitted_at,
                       a.auto_score,
                       a.manual_score,
                       a.final_score,
                       a.version
                FROM exam_attempts a
                JOIN exams e ON e.id = a.exam_id
                WHERE a.id = ?
                  AND e.teacher_id = ?
                """ + (forUpdate ? " FOR UPDATE OF a" : "");

        List<AttemptHeaderRow> rows = jdbcTemplate.query(sql, (rs, rowNum) -> new AttemptHeaderRow(
                rs.getObject("attempt_id", UUID.class),
                rs.getObject("exam_id", UUID.class),
                rs.getObject("course_id", UUID.class),
                rs.getObject("teacher_id", UUID.class),
                rs.getString("exam_kind"),
                rs.getString("exam_title"),
                rs.getBigDecimal("total_marks"),
                rs.getObject("student_id", UUID.class),
                rs.getInt("attempt_no"),
                rs.getString("status"),
                rs.getString("submit_reason"),
                toInstant(rs.getTimestamp("started_at")),
                toInstant(rs.getTimestamp("submitted_at")),
                rs.getBigDecimal("auto_score"),
                rs.getBigDecimal("manual_score"),
                rs.getBigDecimal("final_score"),
                rs.getLong("version")
        ), attemptId, teacherId);

        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    private static PendingAttemptRow mapPendingRow(ResultSet rs) throws SQLException {
        int totalEssays = rs.getInt("total_essay_count");
        int gradedEssays = rs.getInt("graded_essay_count");
        return new PendingAttemptRow(
                rs.getObject("attempt_id", UUID.class),
                rs.getObject("exam_id", UUID.class),
                rs.getObject("course_id", UUID.class),
                rs.getObject("teacher_id", UUID.class),
                rs.getString("exam_kind"),
                rs.getString("exam_title"),
                rs.getBigDecimal("total_marks"),
                rs.getObject("student_id", UUID.class),
                rs.getInt("attempt_no"),
                rs.getString("status"),
                rs.getString("submit_reason"),
                toInstant(rs.getTimestamp("submitted_at")),
                rs.getBigDecimal("auto_score"),
                rs.getBigDecimal("manual_score"),
                rs.getBigDecimal("final_score"),
                rs.getLong("version"),
                totalEssays,
                gradedEssays,
                Math.max(0, totalEssays - gradedEssays)
        );
    }

    private static Instant toInstant(Timestamp ts) {
        return ts != null ? ts.toInstant() : null;
    }

    public record PendingAttemptRow(
            UUID attemptId,
            UUID examId,
            UUID courseId,
            UUID teacherId,
            String examKind,
            String examTitle,
            BigDecimal totalMarks,
            UUID studentId,
            int attemptNo,
            String status,
            String submitReason,
            Instant submittedAt,
            BigDecimal autoScore,
            BigDecimal manualScore,
            BigDecimal finalScore,
            long scoreVersion,
            int totalEssayCount,
            int gradedEssayCount,
            int pendingEssayCount
    ) {
    }

    public record AttemptHeaderRow(
            UUID attemptId,
            UUID examId,
            UUID courseId,
            UUID teacherId,
            String examKind,
            String examTitle,
            BigDecimal totalMarks,
            UUID studentId,
            int attemptNo,
            String status,
            String submitReason,
            Instant startedAt,
            Instant submittedAt,
            BigDecimal autoScore,
            BigDecimal manualScore,
            BigDecimal finalScore,
            long scoreVersion
    ) {
    }

    public record AttemptQuestionAnswerRow(
            Long examQuestionId,
            String type,
            String text,
            String imageKey,
            BigDecimal marks,
            String explanation,
            int sortOrder,
            Long attemptAnswerId,
            String answerText,
            String answerImageKey,
            Boolean isCorrect,
            BigDecimal score,
            UUID gradedBy,
            Instant gradedAt,
            String feedback
    ) {
    }
}
