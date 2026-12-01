package com.elsaidi.TalebSaidi.grading.infrastructure;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.math.RoundingMode;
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

    public List<UUID> findDistinctAttemptStudentIdsForTeacher(UUID teacherId, UUID examId) {
        String sql = """
                SELECT DISTINCT a.student_id
                FROM exam_attempts a
                JOIN exams e ON e.id = a.exam_id
                WHERE e.teacher_id = ?
                  AND a.exam_id = ?
                """;
        return jdbcTemplate.query(sql, (rs, rowNum) -> rs.getObject("student_id", UUID.class), teacherId, examId);
    }

    public Optional<ExamReportSummaryData> getExamReportSummary(UUID teacherId, UUID examId) {
        String sql = """
                WITH official_student_attempts AS (
                    SELECT DISTINCT ON (a.student_id)
                           a.id,
                           a.exam_id,
                           a.student_id,
                           a.status,
                           a.final_score
                    FROM exam_attempts a
                    JOIN exams e ON e.id = a.exam_id
                    WHERE a.exam_id = ? AND e.teacher_id = ?
                    ORDER BY a.student_id,
                             CASE a.status
                                 WHEN 'GRADED' THEN 1
                                 WHEN 'PENDING_MANUAL' THEN 2
                                 WHEN 'SUBMITTED' THEN 3
                                 ELSE 4
                             END ASC,
                             CASE WHEN e.score_aggregation_policy = 'FIRST_ATTEMPT' THEN a.attempt_no ELSE NULL END ASC NULLS LAST,
                             CASE WHEN e.score_aggregation_policy = 'HIGHEST_SCORE' THEN a.final_score ELSE NULL END DESC NULLS LAST,
                             CASE WHEN e.score_aggregation_policy IN ('HIGHEST_SCORE', 'LATEST_ATTEMPT') THEN a.attempt_no ELSE NULL END DESC NULLS LAST,
                             a.id ASC
                ),
                raw_attempt_counts AS (
                    SELECT a.exam_id,
                           COUNT(a.id) AS total_attempts,
                           COUNT(DISTINCT a.student_id) AS unique_students_count
                    FROM exam_attempts a
                    JOIN exams e ON e.id = a.exam_id
                    WHERE a.exam_id = ? AND e.teacher_id = ?
                    GROUP BY a.exam_id
                )
                SELECT e.id AS exam_id,
                       e.title AS exam_title,
                       e.kind AS exam_kind,
                       e.course_id,
                       e.score_aggregation_policy,
                       e.total_marks,
                       COALESCE(rc.unique_students_count, 0) AS unique_students_count,
                       COALESCE(rc.total_attempts, 0) AS total_attempts,
                       COUNT(oa.id) FILTER (WHERE oa.status = 'GRADED') AS completed_attempts,
                       COUNT(oa.id) FILTER (WHERE oa.status = 'PENDING_MANUAL') AS pending_manual_attempts,
                       COUNT(oa.id) FILTER (WHERE oa.status = 'IN_PROGRESS') AS in_progress_attempts,
                       COALESCE(AVG(oa.final_score) FILTER (WHERE oa.status = 'GRADED'), 0.0) AS average_score,
                       COALESCE(MAX(oa.final_score) FILTER (WHERE oa.status = 'GRADED'), 0.0) AS max_score,
                       COALESCE(MIN(oa.final_score) FILTER (WHERE oa.status = 'GRADED'), 0.0) AS min_score,
                       COUNT(oa.id) FILTER (WHERE oa.status = 'GRADED' AND oa.final_score >= (e.total_marks * 0.50)) AS pass_count,
                       COUNT(oa.id) FILTER (WHERE oa.status = 'GRADED' AND oa.final_score < (e.total_marks * 0.50)) AS fail_count
                FROM exams e
                LEFT JOIN raw_attempt_counts rc ON rc.exam_id = e.id
                LEFT JOIN official_student_attempts oa ON oa.exam_id = e.id
                WHERE e.id = ? AND e.teacher_id = ?
                GROUP BY e.id, e.title, e.kind, e.course_id, e.score_aggregation_policy, e.total_marks,
                         rc.unique_students_count, rc.total_attempts
                """;

        List<ExamReportSummaryData> rows = jdbcTemplate.query(sql, (rs, rowNum) -> new ExamReportSummaryData(
                rs.getObject("exam_id", UUID.class),
                rs.getString("exam_title"),
                rs.getString("exam_kind"),
                rs.getObject("course_id", UUID.class),
                rs.getString("score_aggregation_policy"),
                rs.getBigDecimal("total_marks"),
                rs.getLong("unique_students_count"),
                rs.getLong("total_attempts"),
                rs.getLong("completed_attempts"),
                rs.getLong("pending_manual_attempts"),
                rs.getLong("in_progress_attempts"),
                BigDecimal.valueOf(rs.getDouble("average_score")).setScale(2, RoundingMode.HALF_UP),
                rs.getBigDecimal("max_score") != null ? rs.getBigDecimal("max_score").setScale(2, RoundingMode.HALF_UP) : BigDecimal.ZERO.setScale(2),
                rs.getBigDecimal("min_score") != null ? rs.getBigDecimal("min_score").setScale(2, RoundingMode.HALF_UP) : BigDecimal.ZERO.setScale(2),
                rs.getLong("pass_count"),
                rs.getLong("fail_count")
        ), examId, teacherId, examId, teacherId, examId, teacherId);

        return rows.stream().findFirst();
    }

    public List<QuestionAnalyticsData> getExamQuestionsAnalytics(UUID teacherId, UUID examId) {
        String sql = """
                SELECT eq.id AS exam_question_id,
                       eq.sort_order,
                       eq.type,
                       eq.text,
                       eq.marks,
                       COUNT(aa.id) FILTER (WHERE a.status IN ('GRADED', 'PENDING_MANUAL')) AS total_answers,
                       COUNT(aa.id) FILTER (WHERE a.status IN ('GRADED', 'PENDING_MANUAL') AND aa.is_correct = true) AS correct_answers,
                       COUNT(aa.id) FILTER (WHERE a.status IN ('GRADED', 'PENDING_MANUAL') AND aa.is_correct = false) AS incorrect_answers,
                       COALESCE(AVG(aa.score) FILTER (WHERE a.status IN ('GRADED', 'PENDING_MANUAL')), 0.0) AS average_score
                FROM exam_questions eq
                JOIN exams e ON e.id = eq.exam_id
                LEFT JOIN exam_attempts a ON a.exam_id = eq.exam_id
                LEFT JOIN attempt_answers aa ON aa.attempt_id = a.id AND aa.exam_question_id = eq.id
                WHERE eq.exam_id = ? AND e.teacher_id = ?
                GROUP BY eq.id, eq.sort_order, eq.type, eq.text, eq.marks
                ORDER BY (CASE WHEN COUNT(aa.id) FILTER (WHERE a.status IN ('GRADED', 'PENDING_MANUAL')) > 0
                               THEN (COUNT(aa.id) FILTER (WHERE a.status IN ('GRADED', 'PENDING_MANUAL') AND aa.is_correct = false)::decimal
                                     / COUNT(aa.id) FILTER (WHERE a.status IN ('GRADED', 'PENDING_MANUAL')))
                               ELSE 0 END) DESC, eq.sort_order ASC
                """;

        return jdbcTemplate.query(sql, (rs, rowNum) -> new QuestionAnalyticsData(
                rs.getLong("exam_question_id"),
                rs.getInt("sort_order"),
                rs.getString("type"),
                rs.getString("text"),
                rs.getBigDecimal("marks"),
                rs.getLong("total_answers"),
                rs.getLong("correct_answers"),
                rs.getLong("incorrect_answers"),
                BigDecimal.valueOf(rs.getDouble("average_score")).setScale(2, RoundingMode.HALF_UP)
        ), examId, teacherId);
    }

    public Page<StudentReportAttemptRow> findStudentExamScoresReport(
            UUID teacherId,
            UUID examId,
            Collection<UUID> matchedStudentIds,
            Pageable pageable) {
        StringBuilder where = new StringBuilder(" WHERE e.teacher_id = :teacherId AND a.exam_id = :examId ");
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("teacherId", teacherId)
                .addValue("examId", examId);

        if (matchedStudentIds != null) {
            if (matchedStudentIds.isEmpty()) {
                return Page.empty(pageable);
            }
            where.append(" AND a.student_id IN (:matchedStudentIds) ");
            params.addValue("matchedStudentIds", matchedStudentIds);
        }

        String countSql = """
                SELECT COUNT(DISTINCT a.student_id)
                FROM exam_attempts a
                JOIN exams e ON e.id = a.exam_id
                """ + where;

        Long totalObj = namedJdbc.queryForObject(countSql, params, Long.class);
        long total = totalObj != null ? totalObj : 0L;
        if (total == 0L) {
            return new PageImpl<>(List.of(), pageable, 0L);
        }

        String selectSql = """
                WITH official_student_attempts AS (
                    SELECT DISTINCT ON (a.student_id)
                           a.id AS attempt_id,
                           a.student_id,
                           a.attempt_no,
                           a.status,
                           a.submit_reason,
                           a.started_at,
                           a.submitted_at,
                           a.auto_score,
                           a.manual_score,
                           a.final_score,
                           e.score_aggregation_policy,
                           e.total_marks
                    FROM exam_attempts a
                    JOIN exams e ON e.id = a.exam_id
                    """ + where + """
                    ORDER BY a.student_id,
                             CASE a.status
                                 WHEN 'GRADED' THEN 1
                                 WHEN 'PENDING_MANUAL' THEN 2
                                 WHEN 'SUBMITTED' THEN 3
                                 ELSE 4
                             END ASC,
                             CASE WHEN e.score_aggregation_policy = 'FIRST_ATTEMPT' THEN a.attempt_no ELSE NULL END ASC NULLS LAST,
                             CASE WHEN e.score_aggregation_policy = 'HIGHEST_SCORE' THEN a.final_score ELSE NULL END DESC NULLS LAST,
                             CASE WHEN e.score_aggregation_policy IN ('HIGHEST_SCORE', 'LATEST_ATTEMPT') THEN a.attempt_no ELSE NULL END DESC NULLS LAST,
                             a.id ASC
                ),
                student_attempt_stats AS (
                    SELECT a.student_id,
                           COUNT(a.id)::int AS attempts_count,
                           (ARRAY_AGG(a.final_score ORDER BY a.attempt_no ASC, a.id ASC) FILTER (WHERE a.status = 'GRADED'))[1] AS first_score,
                           MAX(a.final_score) FILTER (WHERE a.status = 'GRADED') AS highest_score,
                           (ARRAY_AGG(a.final_score ORDER BY a.attempt_no DESC, a.id ASC) FILTER (WHERE a.status = 'GRADED'))[1] AS latest_score
                    FROM exam_attempts a
                    JOIN exams e ON e.id = a.exam_id
                    """ + where + """
                    GROUP BY a.student_id
                )
                SELECT oa.attempt_id,
                       oa.student_id,
                       oa.attempt_no,
                       COALESCE(st.attempts_count, 1) AS attempts_count,
                       oa.score_aggregation_policy,
                       oa.status,
                       oa.submit_reason,
                       oa.started_at,
                       oa.submitted_at,
                       oa.auto_score,
                       oa.manual_score,
                       oa.final_score,
                       st.first_score,
                       st.highest_score,
                       st.latest_score,
                       oa.total_marks
                FROM official_student_attempts oa
                LEFT JOIN student_attempt_stats st ON st.student_id = oa.student_id
                ORDER BY oa.final_score DESC NULLS LAST, oa.submitted_at DESC NULLS LAST, oa.attempt_id ASC
                LIMIT :limit OFFSET :offset
                """;

        params.addValue("limit", pageable.getPageSize());
        params.addValue("offset", pageable.getOffset());

        List<StudentReportAttemptRow> rows = namedJdbc.query(selectSql, params, (rs, rowNum) -> new StudentReportAttemptRow(
                rs.getObject("attempt_id", UUID.class),
                rs.getObject("student_id", UUID.class),
                rs.getInt("attempt_no"),
                rs.getInt("attempts_count"),
                rs.getString("score_aggregation_policy"),
                rs.getString("status"),
                rs.getString("submit_reason"),
                toInstant(rs.getTimestamp("started_at")),
                toInstant(rs.getTimestamp("submitted_at")),
                rs.getBigDecimal("auto_score"),
                rs.getBigDecimal("manual_score"),
                rs.getBigDecimal("final_score"),
                rs.getBigDecimal("first_score"),
                rs.getBigDecimal("highest_score"),
                rs.getBigDecimal("latest_score"),
                rs.getBigDecimal("total_marks")
        ));

        return new PageImpl<>(rows, pageable, total);
    }

    /**
     * Lists every individual attempt of {@code studentId} for {@code examId} inside {@code teacherId}'s space,
     * annotating which attempt is the canonical official attempt per {@code e.score_aggregation_policy}.
     */
    public List<StudentSingleAttemptRow> findStudentAttemptsForExam(UUID teacherId, UUID examId, UUID studentId) {
        String sql = """
                WITH official_attempt AS (
                    SELECT a.id
                    FROM exam_attempts a
                    JOIN exams e ON e.id = a.exam_id
                    WHERE a.exam_id = ? AND e.teacher_id = ? AND a.student_id = ?
                    ORDER BY CASE a.status
                                 WHEN 'GRADED' THEN 1
                                 WHEN 'PENDING_MANUAL' THEN 2
                                 WHEN 'SUBMITTED' THEN 3
                                 ELSE 4
                             END ASC,
                             CASE WHEN e.score_aggregation_policy = 'FIRST_ATTEMPT' THEN a.attempt_no ELSE NULL END ASC NULLS LAST,
                             CASE WHEN e.score_aggregation_policy = 'HIGHEST_SCORE' THEN a.final_score ELSE NULL END DESC NULLS LAST,
                             CASE WHEN e.score_aggregation_policy IN ('HIGHEST_SCORE', 'LATEST_ATTEMPT') THEN a.attempt_no ELSE NULL END DESC NULLS LAST,
                             a.id ASC
                    LIMIT 1
                )
                SELECT a.id AS attempt_id,
                       a.attempt_no,
                       a.status,
                       a.submit_reason,
                       a.started_at,
                       a.submitted_at,
                       a.auto_score,
                       a.manual_score,
                       a.final_score,
                       e.total_marks,
                       (a.id = (SELECT id FROM official_attempt)) AS is_official
                FROM exam_attempts a
                JOIN exams e ON e.id = a.exam_id
                WHERE a.exam_id = ? AND e.teacher_id = ? AND a.student_id = ?
                ORDER BY a.attempt_no ASC, a.id ASC
                """;
        return jdbcTemplate.query(sql, (rs, rowNum) -> new StudentSingleAttemptRow(
                rs.getObject("attempt_id", UUID.class),
                rs.getInt("attempt_no"),
                rs.getString("status"),
                rs.getString("submit_reason"),
                toInstant(rs.getTimestamp("started_at")),
                toInstant(rs.getTimestamp("submitted_at")),
                rs.getBigDecimal("auto_score"),
                rs.getBigDecimal("manual_score"),
                rs.getBigDecimal("final_score"),
                rs.getBigDecimal("total_marks"),
                rs.getBoolean("is_official")
        ), examId, teacherId, studentId, examId, teacherId, studentId);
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

    public record ExamReportSummaryData(
            UUID examId,
            String examTitle,
            String examKind,
            UUID courseId,
            String scoreAggregationPolicy,
            BigDecimal totalMarks,
            long uniqueStudentsCount,
            long totalAttempts,
            long completedAttempts,
            long pendingManualAttempts,
            long inProgressAttempts,
            BigDecimal averageScore,
            BigDecimal maxScore,
            BigDecimal minScore,
            long passCount,
            long failCount
    ) {
    }

    public record QuestionAnalyticsData(
            Long examQuestionId,
            int sortOrder,
            String type,
            String text,
            BigDecimal marks,
            long totalAnswersCount,
            long correctAnswersCount,
            long incorrectAnswersCount,
            BigDecimal averageScore
    ) {
    }

    public record StudentReportAttemptRow(
            UUID attemptId,
            UUID studentId,
            int attemptNo,
            int attemptsCount,
            String scoreAggregationPolicy,
            String status,
            String submitReason,
            Instant startedAt,
            Instant submittedAt,
            BigDecimal autoScore,
            BigDecimal manualScore,
            BigDecimal finalScore,
            BigDecimal firstScore,
            BigDecimal highestScore,
            BigDecimal latestScore,
            BigDecimal totalMarks
    ) {
    }

    public record StudentSingleAttemptRow(
            UUID attemptId,
            int attemptNo,
            String status,
            String submitReason,
            Instant startedAt,
            Instant submittedAt,
            BigDecimal autoScore,
            BigDecimal manualScore,
            BigDecimal finalScore,
            BigDecimal totalMarks,
            boolean official
    ) {
    }
}
