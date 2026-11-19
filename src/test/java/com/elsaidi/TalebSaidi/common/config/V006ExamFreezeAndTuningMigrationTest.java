package com.elsaidi.TalebSaidi.common.config;

import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.condition.EnabledIf;

import java.sql.Array;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@EnabledIf("com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer#isAvailable")
class V006ExamFreezeAndTuningMigrationTest {

    private static Postgres18TestServer postgres;

    @BeforeAll
    static void setUpDatabase() {
        postgres = Postgres18TestServer.start();
        Flyway flyway = Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .target("006")
                .validateOnMigrate(true)
                .cleanDisabled(true)
                .outOfOrder(false)
                .load();

        MigrateResult result = flyway.migrate();
        assertThat(result.success).isTrue();
        assertThat(result.targetSchemaVersion).isEqualTo("006");
        assertThat(result.migrationsExecuted).isEqualTo(6);
        flyway.validate();
    }

    @AfterAll
    static void tearDownDatabase() {
        if (postgres != null) {
            postgres.close();
        }
    }

    private static Connection openConnection() throws SQLException {
        return DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }

    @Test
    @Order(1)
    @DisplayName("V006 should configure exam freeze triggers and exam_attempts fillfactor=80 / autovacuum=0.02 on PostgreSQL 18")
    void v006_shouldCreateFreezeTriggersAndConfigureAttemptStorageOptions() throws SQLException {
        try (Connection conn = openConnection(); Statement stmt = conn.createStatement()) {
            Set<String> triggers = new HashSet<>();
            try (ResultSet rs = stmt.executeQuery(
                    "SELECT tgname FROM pg_trigger WHERE NOT tgisinternal")) {
                while (rs.next()) {
                    triggers.add(rs.getString(1));
                }
            }
            assertThat(triggers).contains(
                    "trg_exam_questions_frozen",
                    "trg_exam_options_frozen",
                    "trg_exam_unfreeze_forbidden"
            );

            try (ResultSet rs = stmt.executeQuery(
                    "SELECT reloptions FROM pg_class WHERE relname = 'exam_attempts'")) {
                assertThat(rs.next()).isTrue();
                Array relOptionsArr = rs.getArray(1);
                assertThat(relOptionsArr).isNotNull();
                String[] options = (String[]) relOptionsArr.getArray();
                List<String> optionList = Arrays.asList(options);
                assertThat(optionList).contains(
                        "fillfactor=80",
                        "autovacuum_vacuum_scale_factor=0.02"
                );
            }
        }
    }

    @Test
    @Order(2)
    @DisplayName("BR-07 Frozen Exam Snapshot: draft exam allows edits, but once PUBLISHED with an active attempt, questions/options/marks/status-revert are strictly frozen while bank question remains editable")
    void v006_br07_publishedExamSnapshot_shouldBeImmutableOnOngoingAttempt() throws SQLException {
        try (Connection conn = openConnection()) {
            UUID teacher = createTeacher(conn, "+201800000001", "أ/ محمود الفيزياء", "t-v006-freeze");
            UUID student = createUser(conn, "+201800000002", "طالب داخل الامتحان", "STUDENT");
            UUID course = createCourse(conn, teacher, "فيزياء حديثة", "modern-phys");

            // 1. Create a question in the Question Bank
            UUID bankQuestionId;
            try (PreparedStatement ps = conn.prepareStatement("""
                    INSERT INTO questions (teacher_id, type, text, marks, created_by)
                    VALUES (?, 'MCQ_SINGLE', 'ما وحدة قياس ثابت بلانك؟', 5.00, ?)
                    RETURNING id
                    """)) {
                ps.setObject(1, teacher);
                ps.setObject(2, teacher);
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    bankQuestionId = rs.getObject(1, UUID.class);
                }
            }

            // 2. Create a DRAFT exam and copy question + options (Copy-on-Add Snapshot)
            UUID examId;
            try (PreparedStatement ps = conn.prepareStatement("""
                    INSERT INTO exams (teacher_id, course_id, kind, title, starts_at, ends_at, duration_min, total_marks, status, created_by)
                    VALUES (?, ?, 'EXAM', 'امتحان الفصل الخامس', now() - interval '10 minutes', now() + interval '2 hours', 45, 5.00, 'DRAFT', ?)
                    RETURNING id
                    """)) {
                ps.setObject(1, teacher);
                ps.setObject(2, course);
                ps.setObject(3, teacher);
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    examId = rs.getObject(1, UUID.class);
                }
            }

            long q1Id = insertExamQuestion(conn, examId, bankQuestionId, "ما وحدة قياس ثابت بلانك؟", 5.00, 1);
            long opt1Id = insertExamOption(conn, q1Id, "جول . ثانية", true, 1);
            long opt2Id = insertExamOption(conn, q1Id, "واط / ثانية", false, 2);
            long tempOptId = insertExamOption(conn, q1Id, "اختيار مؤقت للمسودة", false, 3);

            // While exam is DRAFT: editing and deleting snapshot questions/options MUST succeed
            try (PreparedStatement ps = conn.prepareStatement("UPDATE exam_questions SET marks = 5.00 WHERE id = ?")) {
                ps.setLong(1, q1Id);
                assertThat(ps.executeUpdate()).isEqualTo(1);
            }
            try (PreparedStatement ps = conn.prepareStatement("DELETE FROM exam_question_options WHERE id = ?")) {
                ps.setLong(1, tempOptId);
                assertThat(ps.executeUpdate()).isEqualTo(1);
            }

            // 3. Publish the exam and start a student's attempt
            try (PreparedStatement ps = conn.prepareStatement(
                    "UPDATE exams SET status = 'PUBLISHED', approved_by = ? WHERE id = ?")) {
                ps.setObject(1, teacher);
                ps.setObject(2, examId);
                assertThat(ps.executeUpdate()).isEqualTo(1);
            }

            UUID attemptId;
            try (PreparedStatement ps = conn.prepareStatement("""
                    INSERT INTO exam_attempts (exam_id, student_id, attempt_no, deadline_at, answers_draft)
                    VALUES (?, ?, 1, now() + interval '45 minutes', ?::jsonb)
                    RETURNING id
                    """)) {
                ps.setObject(1, examId);
                ps.setObject(2, student);
                ps.setString(3, "{\"" + q1Id + "\":{\"o\":[" + opt1Id + "]}}");
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    attemptId = rs.getObject(1, UUID.class);
                }
            }
            assertThat(attemptId).isNotNull();

            // 4. Frozen Exam Guard on exam_questions: INSERT / UPDATE / DELETE MUST all fail with 23514
            assertThatThrownBy(() -> insertExamQuestion(conn, examId, null, "سؤال مضاف بعد النشر", 2.00, 2))
                    .isInstanceOf(SQLException.class)
                    .extracting(ex -> ((SQLException) ex).getSQLState())
                    .isEqualTo("23514");

            assertThatThrownBy(() -> {
                try (PreparedStatement ps = conn.prepareStatement("UPDATE exam_questions SET marks = 10.00 WHERE id = ?")) {
                    ps.setLong(1, q1Id);
                    ps.executeUpdate();
                }
            }).isInstanceOf(SQLException.class)
              .extracting(ex -> ((SQLException) ex).getSQLState())
              .isEqualTo("23514");

            assertThatThrownBy(() -> {
                try (PreparedStatement ps = conn.prepareStatement("DELETE FROM exam_questions WHERE id = ?")) {
                    ps.setLong(1, q1Id);
                    ps.executeUpdate();
                }
            }).isInstanceOf(SQLException.class)
              .extracting(ex -> ((SQLException) ex).getSQLState())
              .isEqualTo("23514");

            // 5. Frozen Exam Guard on exam_question_options: INSERT / UPDATE / DELETE MUST all fail with 23514
            assertThatThrownBy(() -> insertExamOption(conn, q1Id, "اختيار مضاف بعد النشر", false, 3))
                    .isInstanceOf(SQLException.class)
                    .extracting(ex -> ((SQLException) ex).getSQLState())
                    .isEqualTo("23514");

            assertThatThrownBy(() -> {
                try (PreparedStatement ps = conn.prepareStatement("UPDATE exam_question_options SET is_correct = true WHERE id = ?")) {
                    ps.setLong(1, opt2Id);
                    ps.executeUpdate();
                }
            }).isInstanceOf(SQLException.class)
              .extracting(ex -> ((SQLException) ex).getSQLState())
              .isEqualTo("23514");

            assertThatThrownBy(() -> {
                try (PreparedStatement ps = conn.prepareStatement("DELETE FROM exam_question_options WHERE id = ?")) {
                    ps.setLong(1, opt2Id);
                    ps.executeUpdate();
                }
            }).isInstanceOf(SQLException.class)
              .extracting(ex -> ((SQLException) ex).getSQLState())
              .isEqualTo("23514");

            // 6. Anti-bypass Guard on exams: reverting PUBLISHED -> DRAFT or changing total_marks MUST fail with 23514
            assertThatThrownBy(() -> {
                try (PreparedStatement ps = conn.prepareStatement("UPDATE exams SET status = 'DRAFT' WHERE id = ?")) {
                    ps.setObject(1, examId);
                    ps.executeUpdate();
                }
            }).isInstanceOf(SQLException.class)
              .extracting(ex -> ((SQLException) ex).getSQLState())
              .isEqualTo("23514");

            assertThatThrownBy(() -> {
                try (PreparedStatement ps = conn.prepareStatement("UPDATE exams SET total_marks = 99.00 WHERE id = ?")) {
                    ps.setObject(1, examId);
                    ps.executeUpdate();
                }
            }).isInstanceOf(SQLException.class)
              .extracting(ex -> ((SQLException) ex).getSQLState())
              .isEqualTo("23514");

            // 7. Modifying or archiving the original Question Bank row is allowed and does NOT change the student's exam snapshot
            try (PreparedStatement ps = conn.prepareStatement(
                    "UPDATE questions SET text = 'نص معدل في البنك فقط', marks = 50.00, status = 'ARCHIVED' WHERE id = ?")) {
                ps.setObject(1, bankQuestionId);
                assertThat(ps.executeUpdate()).isEqualTo(1);
            }
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT text, marks FROM exam_questions WHERE id = ?")) {
                ps.setLong(1, q1Id);
                try (ResultSet rs = ps.executeQuery()) {
                    assertThat(rs.next()).isTrue();
                    assertThat(rs.getString(1)).isEqualTo("ما وحدة قياس ثابت بلانك؟");
                    assertThat(rs.getBigDecimal(2)).isEqualByComparingTo("5.00");
                }
            }

            // 8. Archiving the published exam (PUBLISHED -> ARCHIVED) is allowed and keeps snapshot frozen
            try (PreparedStatement ps = conn.prepareStatement("UPDATE exams SET status = 'ARCHIVED' WHERE id = ?")) {
                ps.setObject(1, examId);
                assertThat(ps.executeUpdate()).isEqualTo(1);
            }
            assertThatThrownBy(() -> {
                try (PreparedStatement ps = conn.prepareStatement("UPDATE exam_questions SET text = 'تعديل بعد الأرشفة' WHERE id = ?")) {
                    ps.setLong(1, q1Id);
                    ps.executeUpdate();
                }
            }).isInstanceOf(SQLException.class)
              .extracting(ex -> ((SQLException) ex).getSQLState())
              .isEqualTo("23514");
        }
    }

    @Test
    @Order(3)
    @DisplayName("DB-002 Live EXPLAIN (ANALYZE, BUFFERS) on PostgreSQL 18.6: all 9 hot queries must utilize their designated indexes")
    void v006_db002_explainAnalyzeOnPostgres18_shouldUseDesignatedIndexesForAll9HotQueries() throws SQLException {
        try (Connection conn = openConnection(); Statement stmt = conn.createStatement()) {
            // Force planner to prefer available index paths even on small test tables so we verify index usability
            stmt.execute("SET enable_seqscan = off");

            assertExplainUsesIndex(stmt, """
                    EXPLAIN (ANALYZE, BUFFERS)
                    SELECT id, teacher_id, title, slug, price_minor, published_at
                    FROM courses
                    WHERE status = 'PUBLISHED' AND grade_level = 'SEC_3'
                    ORDER BY published_at DESC LIMIT 20
                    """, "ix_courses_listing");

            assertExplainUsesIndex(stmt, """
                    EXPLAIN (ANALYZE, BUFFERS)
                    SELECT id, section_id, title, sort_order
                    FROM lessons
                    WHERE course_id = '00000000-0000-7000-8000-000000000001'::uuid
                    ORDER BY section_id, sort_order
                    """, "ix_lessons_course");

            assertExplainUsesIndex(stmt, """
                    EXPLAIN (ANALYZE, BUFFERS)
                    SELECT id, title, created_by
                    FROM lessons
                    WHERE course_id = '00000000-0000-7000-8000-000000000001'::uuid
                      AND status = 'PENDING_REVIEW'
                    """, "ix_lessons_review");

            assertExplainUsesIndex(stmt, """
                    EXPLAIN (ANALYZE, BUFFERS)
                    SELECT ac.id, ac.batch_id, ac.status
                    FROM activation_codes ac
                    WHERE ac.code_hash = repeat('a', 64)::char(64) AND ac.status = 'NEW'
                    """, "ux_activation_code_hash");

            assertExplainUsesIndex(stmt, """
                    EXPLAIN (ANALYZE, BUFFERS)
                    SELECT id FROM exam_attempts
                    WHERE status = 'IN_PROGRESS' AND deadline_at < now()
                    ORDER BY deadline_at LIMIT 100 FOR UPDATE SKIP LOCKED
                    """, "ix_attempt_deadline");

            assertExplainUsesIndex(stmt, """
                    EXPLAIN (ANALYZE, BUFFERS)
                    SELECT id, student_id, submitted_at FROM exam_attempts
                    WHERE exam_id = '00000000-0000-7000-8000-000000000002'::uuid
                      AND status = 'PENDING_MANUAL'
                    ORDER BY submitted_at ASC LIMIT 50
                    """, "ix_attempt_grading");

            assertExplainUsesIndex(stmt, """
                    EXPLAIN (ANALYZE, BUFFERS)
                    SELECT id, exam_id, status, final_score, started_at
                    FROM exam_attempts
                    WHERE student_id = '00000000-0000-7000-8000-000000000003'::uuid
                    ORDER BY started_at DESC LIMIT 20
                    """, "ix_attempt_student");

            assertExplainUsesIndex(stmt, """
                    EXPLAIN (ANALYZE, BUFFERS)
                    SELECT COUNT(*) FROM attempt_answers
                    WHERE attempt_id = '00000000-0000-7000-8000-000000000004'::uuid
                      AND score IS NULL
                    """, "ix_answers_ungraded");

            assertExplainUsesIndex(stmt, """
                    EXPLAIN (ANALYZE, BUFFERS)
                    SELECT COUNT(*) FROM notifications
                    WHERE user_id = '00000000-0000-7000-8000-000000000003'::uuid
                      AND read_at IS NULL
                    """, "ix_notif_unread");

            stmt.execute("RESET enable_seqscan");
        }
    }

    private static void assertExplainUsesIndex(Statement stmt, String explainSql, String expectedIndexName) throws SQLException {
        StringBuilder plan = new StringBuilder();
        try (ResultSet rs = stmt.executeQuery(explainSql)) {
            while (rs.next()) {
                plan.append(rs.getString(1)).append('\n');
            }
        }
        assertThat(plan.toString())
                .as("EXPLAIN (ANALYZE, BUFFERS) plan must use index `%s`", expectedIndexName)
                .contains(expectedIndexName);
    }

    private static UUID createUser(Connection conn, String phone, String fullName, String role) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO users (phone, password_hash, full_name, role, status) VALUES (?, '$2a$10$dummy', ?, ?, 'ACTIVE') RETURNING id")) {
            ps.setString(1, phone);
            ps.setString(2, fullName);
            ps.setString(3, role);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getObject(1, UUID.class);
            }
        }
    }

    private static UUID createTeacher(Connection conn, String phone, String displayName, String slug) throws SQLException {
        UUID userId = createUser(conn, phone, displayName, "TEACHER");
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO teacher_profiles (user_id, display_name, slug, subject) VALUES (?, ?, ?, 'Physics')")) {
            ps.setObject(1, userId);
            ps.setString(2, displayName);
            ps.setString(3, slug);
            ps.executeUpdate();
        }
        return userId;
    }

    private static UUID createCourse(Connection conn, UUID teacherId, String title, String slug) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO courses (teacher_id, title, slug, grade_level, status, created_by, approved_by, published_at) " +
                        "VALUES (?, ?, ?, 'SEC_3', 'PUBLISHED', ?, ?, now()) RETURNING id")) {
            ps.setObject(1, teacherId);
            ps.setString(2, title);
            ps.setString(3, slug);
            ps.setObject(4, teacherId);
            ps.setObject(5, teacherId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getObject(1, UUID.class);
            }
        }
    }

    private static long insertExamQuestion(Connection conn, UUID examId, UUID sourceQuestionId, String text, double marks, int sortOrder) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO exam_questions (exam_id, source_question_id, type, text, marks, sort_order) " +
                        "VALUES (?, ?, 'MCQ_SINGLE', ?, ?, ?) RETURNING id")) {
            ps.setObject(1, examId);
            ps.setObject(2, sourceQuestionId);
            ps.setString(3, text);
            ps.setBigDecimal(4, java.math.BigDecimal.valueOf(marks));
            ps.setInt(5, sortOrder);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private static long insertExamOption(Connection conn, long examQuestionId, String text, boolean isCorrect, int sortOrder) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO exam_question_options (exam_question_id, text, is_correct, sort_order) " +
                        "VALUES (?, ?, ?, ?) RETURNING id")) {
            ps.setLong(1, examQuestionId);
            ps.setString(2, text);
            ps.setBoolean(3, isCorrect);
            ps.setInt(4, sortOrder);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }
}
