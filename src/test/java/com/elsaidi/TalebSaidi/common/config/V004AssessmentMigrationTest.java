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

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@EnabledIf("com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer#isAvailable")
class V004AssessmentMigrationTest {

    private static Postgres18TestServer postgres;
    private static int phoneSeq = 0;

    @BeforeAll
    static void setUpDatabase() {
        postgres = Postgres18TestServer.start();
        Flyway flyway = Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .target("004")
                .validateOnMigrate(true)
                .cleanDisabled(true)
                .outOfOrder(false)
                .load();
        MigrateResult result = flyway.migrate();
        assertThat(result.success).isTrue();
        assertThat(result.targetSchemaVersion).isEqualTo("004");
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

    private static String sqlState(Throwable t) {
        return ((SQLException) t).getSQLState();
    }

    // ---------------------------------------------------------------- tests

    @Test
    @Order(1)
    @DisplayName("V004 should create all 7 assessment tables and all required indexes on PostgreSQL 18")
    void v004_shouldCreateTablesAndIndexes() throws SQLException {
        List<String> tables = List.of("questions", "question_options", "exams", "exam_questions",
                "exam_question_options", "exam_attempts", "attempt_answers");
        List<String> indexes = List.of("ix_questions_teacher", "ix_qoptions_question", "ix_exams_course",
                "ix_exams_lesson", "ix_exams_window", "ix_examq_exam", "ix_examopt_question",
                "ux_attempt_no", "ux_attempt_one_active", "ix_attempt_deadline", "ix_attempt_grading",
                "ix_attempt_student", "ux_answer", "ix_answers_ungraded");
        try (Connection c = openConnection(); Statement s = c.createStatement()) {
            Set<String> t = new HashSet<>();
            try (ResultSet rs = s.executeQuery("SELECT table_name FROM information_schema.tables WHERE table_schema='public'")) {
                while (rs.next()) t.add(rs.getString(1));
            }
            assertThat(t).containsAll(tables);
            Set<String> i = new HashSet<>();
            try (ResultSet rs = s.executeQuery("SELECT indexname FROM pg_indexes WHERE schemaname='public'")) {
                while (rs.next()) i.add(rs.getString(1));
            }
            assertThat(i).containsAll(indexes);
        }
    }

    @Test
    @Order(2)
    @DisplayName("Exam CHECKs: window/duration for EXAM (BR-06), publish needs approver (BR-02), D-008 default IMMEDIATE, tenant FKs")
    void v004_examConstraints() throws SQLException {
        try (Connection c = openConnection()) {
            Fixture f = fixture(c);

            // HOMEWORK without window is valid; D-008 default policy is IMMEDIATE
            UUID hw = insertExam(c, f.teacher, f.course, null, "HOMEWORK", null, null, null);
            try (PreparedStatement ps = c.prepareStatement("SELECT result_policy, max_attempts, status FROM exams WHERE id=?")) {
                ps.setObject(1, hw);
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    assertThat(rs.getString(1)).isEqualTo("IMMEDIATE");
                    assertThat(rs.getInt(2)).isEqualTo(1);
                    assertThat(rs.getString(3)).isEqualTo("DRAFT");
                }
            }

            // EXAM without window/duration -> 23514 (ck_exam_needs_window)
            assertThatThrownBy(() -> insertExam(c, f.teacher, f.course, null, "EXAM", null, null, null))
                    .isInstanceOf(SQLException.class).extracting(ClassifierHolder::state).isEqualTo("23514");

            // ends_at <= starts_at -> 23514 (ck_exam_window)
            assertThatThrownBy(() -> insertExam(c, f.teacher, f.course, null, "EXAM", "now() + interval '2 hours'", "now() + interval '1 hour'", 30))
                    .isInstanceOf(SQLException.class).extracting(ClassifierHolder::state).isEqualTo("23514");

            // valid EXAM
            UUID exam = insertExam(c, f.teacher, f.course, null, "EXAM", "now()", "now() + interval '2 hours'", 60);

            // publish without approver -> 23514 (ck_exam_published)
            assertThatThrownBy(() -> exec(c, "UPDATE exams SET status='PUBLISHED' WHERE id=?", exam))
                    .isInstanceOf(SQLException.class).extracting(ClassifierHolder::state).isEqualTo("23514");
            exec(c, "UPDATE exams SET status='PUBLISHED', approved_by=created_by WHERE id=?", exam);

            // max_attempts out of range / duration <= 0 -> 23514
            assertThatThrownBy(() -> exec(c, "UPDATE exams SET max_attempts=21 WHERE id=?", exam))
                    .isInstanceOf(SQLException.class).extracting(ClassifierHolder::state).isEqualTo("23514");
            assertThatThrownBy(() -> exec(c, "UPDATE exams SET duration_min=0 WHERE id=?", exam))
                    .isInstanceOf(SQLException.class).extracting(ClassifierHolder::state).isEqualTo("23514");

            // Tenant isolation: teacher B cannot create an exam on teacher A's course -> 23503
            UUID teacherB = createTeacher(c);
            assertThatThrownBy(() -> insertExam(c, teacherB, f.course, null, "HOMEWORK", null, null, null))
                    .isInstanceOf(SQLException.class).extracting(ClassifierHolder::state).isEqualTo("23503");

            // Lesson from another course cannot be attached -> 23503
            Fixture other = fixture(c);
            assertThatThrownBy(() -> insertExam(c, f.teacher, f.course, other.lesson, "HOMEWORK", null, null, null))
                    .isInstanceOf(SQLException.class).extracting(ClassifierHolder::state).isEqualTo("23503");
            // Own lesson is fine
            assertThat(insertExam(c, f.teacher, f.course, f.lesson, "HOMEWORK", null, null, null)).isNotNull();
        }
    }

    @Test
    @Order(3)
    @DisplayName("Question bank + exam snapshot (BR-07): marks>0, cascade options, source_question_id has no FK")
    void v004_questionsAndSnapshot() throws SQLException {
        try (Connection c = openConnection()) {
            Fixture f = fixture(c);
            UUID q = insertQuestion(c, f.teacher, "MCQ_SINGLE", "2+2 = ?", "2.00");
            exec(c, "INSERT INTO question_options (question_id, text, is_correct) VALUES (?, '4', true)", q);

            assertThatThrownBy(() -> insertQuestion(c, f.teacher, "MCQ_SINGLE", "bad", "0"))
                    .isInstanceOf(SQLException.class).extracting(ClassifierHolder::state).isEqualTo("23514");
            assertThatThrownBy(() -> insertQuestion(c, f.teacher, "ORAL", "bad type", "1"))
                    .isInstanceOf(SQLException.class).extracting(ClassifierHolder::state).isEqualTo("23514");

            UUID exam = insertExam(c, f.teacher, f.course, null, "HOMEWORK", null, null, null);
            long eq = insertExamQuestion(c, exam, q, "2+2 = ?", "2.00");
            exec(c, "INSERT INTO exam_question_options (exam_question_id, text, is_correct) VALUES (?, '4', true)", eq);

            // snapshot survives deleting the source question (no FK on source_question_id)
            exec(c, "DELETE FROM question_options WHERE question_id=?", q);
            exec(c, "DELETE FROM questions WHERE id=?", q);
            assertThat(count(c, "SELECT COUNT(*) FROM exam_questions WHERE id=" + eq)).isEqualTo(1);

            assertThatThrownBy(() -> insertExamQuestion(c, exam, null, "neg", "-1"))
                    .isInstanceOf(SQLException.class).extracting(ClassifierHolder::state).isEqualTo("23514");

            // deleting a draft exam cascades to its snapshot questions and options
            exec(c, "DELETE FROM exams WHERE id=?", exam);
            assertThat(count(c, "SELECT COUNT(*) FROM exam_questions WHERE exam_id='" + exam + "'")).isZero();
            assertThat(count(c, "SELECT COUNT(*) FROM exam_question_options WHERE exam_question_id=" + eq)).isZero();
        }
    }

    @Test
    @Order(4)
    @DisplayName("Attempts: BR-08 one active attempt, ux_attempt_no, ck_attempt_submitted, D-014 DISCONNECT_TIMEOUT, JSONB draft default")
    void v004_attemptConstraints() throws SQLException {
        try (Connection c = openConnection()) {
            Fixture f = fixture(c);
            UUID exam = publishedExam(c, f);
            UUID student = createUser(c, "STUDENT");

            UUID a1 = insertAttempt(c, exam, student, 1, "now() + interval '1 hour'");
            try (PreparedStatement ps = c.prepareStatement("SELECT answers_draft::text, version, status FROM exam_attempts WHERE id=?")) {
                ps.setObject(1, a1);
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    assertThat(rs.getString(1)).isEqualTo("{}");
                    assertThat(rs.getLong(2)).isZero();
                    assertThat(rs.getString(3)).isEqualTo("IN_PROGRESS");
                }
            }

            // BR-08: second IN_PROGRESS attempt for same student+exam -> 23505 (ux_attempt_one_active)
            assertThatThrownBy(() -> insertAttempt(c, exam, student, 2, "now() + interval '1 hour'"))
                    .isInstanceOf(SQLException.class).extracting(ClassifierHolder::state).isEqualTo("23505");

            // closing without submitted_at / reason -> 23514 (ck_attempt_submitted)
            assertThatThrownBy(() -> exec(c, "UPDATE exam_attempts SET status='GRADED' WHERE id=?", a1))
                    .isInstanceOf(SQLException.class).extracting(ClassifierHolder::state).isEqualTo("23514");
            // invalid reason -> 23514
            assertThatThrownBy(() -> exec(c, "UPDATE exam_attempts SET status='GRADED', submitted_at=now(), submit_reason='CHEATED' WHERE id=?", a1))
                    .isInstanceOf(SQLException.class).extracting(ClassifierHolder::state).isEqualTo("23514");

            // D-014: disconnect timeout closes the attempt validly
            exec(c, "UPDATE exam_attempts SET status='PENDING_MANUAL', submitted_at=now(), submit_reason='DISCONNECT_TIMEOUT' WHERE id=?", a1);

            // after closing, a new attempt (no 2) is allowed; duplicate attempt_no -> 23505 (ux_attempt_no)
            insertAttempt(c, exam, student, 2, "now() + interval '1 hour'");
            assertThatThrownBy(() -> insertAttempt(c, exam, student, 1, "now() + interval '1 hour'"))
                    .isInstanceOf(SQLException.class).extracting(ClassifierHolder::state).isEqualTo("23505");
            // attempt_no must be >= 1
            assertThatThrownBy(() -> insertAttempt(c, exam, createUser(c, "STUDENT"), 0, "now() + interval '1 hour'"))
                    .isInstanceOf(SQLException.class).extracting(ClassifierHolder::state).isEqualTo("23514");
        }
    }

    @Test
    @Order(5)
    @DisplayName("BR-08 concurrency: 10 simultaneous 'start attempt' requests for same student+exam -> exactly one IN_PROGRESS row")
    void v004_concurrentStartAttempt_exactlyOneWins() throws Exception {
        UUID exam;
        UUID student;
        try (Connection c = openConnection()) {
            Fixture f = fixture(c);
            exam = publishedExam(c, f);
            student = createUser(c, "STUDENT");
        }
        int threads = 10;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        AtomicInteger winners = new AtomicInteger();
        AtomicInteger rejected = new AtomicInteger();
        List<Future<Void>> fs = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            final int attemptNo = i + 1;
            fs.add(pool.submit((Callable<Void>) () -> {
                try (Connection c = openConnection()) {
                    ready.countDown();
                    go.await(10, TimeUnit.SECONDS);
                    try {
                        insertAttempt(c, exam, student, attemptNo, "now() + interval '1 hour'");
                        winners.incrementAndGet();
                    } catch (SQLException e) {
                        if ("23505".equals(e.getSQLState())) rejected.incrementAndGet();
                        else throw e;
                    }
                }
                return null;
            }));
        }
        assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
        go.countDown();
        for (Future<Void> f : fs) f.get(20, TimeUnit.SECONDS);
        pool.shutdown();

        assertThat(winners.get()).isEqualTo(1);
        assertThat(rejected.get()).isEqualTo(threads - 1);
        try (Connection c = openConnection()) {
            assertThat(count(c, "SELECT COUNT(*) FROM exam_attempts WHERE exam_id='" + exam + "' AND student_id='" + student + "' AND status='IN_PROGRESS'")).isEqualTo(1);
        }
    }

    @Test
    @Order(6)
    @DisplayName("Conditional answer save (7.6-2) and auto-submit SKIP LOCKED (7.6-3) patterns work on real PostgreSQL")
    void v004_concurrencyPatterns() throws Exception {
        try (Connection c = openConnection()) {
            Fixture f = fixture(c);
            UUID exam = publishedExam(c, f);
            UUID s1 = createUser(c, "STUDENT");
            UUID s2 = createUser(c, "STUDENT");
            UUID live = insertAttempt(c, exam, s1, 1, "now() + interval '1 hour'");
            UUID expired = insertAttempt(c, exam, s2, 1, "now() - interval '1 minute'");

            String save = "UPDATE exam_attempts SET answers_draft = answers_draft || ?::jsonb, version = version + 1 " +
                    "WHERE id = ? AND student_id = ? AND status = 'IN_PROGRESS' AND deadline_at + interval '5 seconds' > now()";

            // live attempt: saves merge and bump version
            assertThat(save(c, save, "{\"1\":{\"o\":[10]}}", live, s1)).isEqualTo(1);
            assertThat(save(c, save, "{\"2\":{\"t\":\"essay\"}}", live, s1)).isEqualTo(1);
            try (PreparedStatement ps = c.prepareStatement("SELECT jsonb_exists(answers_draft, '1') AND jsonb_exists(answers_draft, '2'), version FROM exam_attempts WHERE id=?")) {
                ps.setObject(1, live);
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    assertThat(rs.getBoolean(1)).isTrue();
                    assertThat(rs.getLong(2)).isEqualTo(2);
                }
            }
            // wrong owner (direct-ID access by another student) -> 0 rows
            assertThat(save(c, save, "{\"3\":{}}", live, s2)).isZero();
            // expired attempt (past deadline + 5s grace) -> 0 rows
            assertThat(save(c, save, "{\"1\":{}}", expired, s2)).isZero();

            // SKIP LOCKED: two workers each lock a different expired attempt
            UUID s3 = createUser(c, "STUDENT");
            UUID expired2 = insertAttempt(c, exam, s3, 1, "now() - interval '2 minutes'");
            String pick = "SELECT id FROM exam_attempts WHERE status='IN_PROGRESS' AND deadline_at < now() " +
                    "AND exam_id = ? ORDER BY deadline_at LIMIT 1 FOR UPDATE SKIP LOCKED";
            try (Connection w1 = openConnection(); Connection w2 = openConnection()) {
                w1.setAutoCommit(false);
                w2.setAutoCommit(false);
                UUID p1 = pickOne(w1, pick, exam);
                UUID p2 = pickOne(w2, pick, exam);
                assertThat(p1).isNotNull();
                assertThat(p2).isNotNull();
                assertThat(p1).isNotEqualTo(p2);
                assertThat(Set.of(p1, p2)).containsExactlyInAnyOrder(expired, expired2);
                // a third worker finds nothing left to process
                try (Connection w3 = openConnection()) {
                    w3.setAutoCommit(false);
                    assertThat(pickOne(w3, pick, exam)).isNull();
                    w3.rollback();
                }
                w1.rollback();
                w2.rollback();
            }
        }
    }

    @Test
    @Order(7)
    @DisplayName("Attempt answers: unique per question, ungraded essay stays NULL, selected_option_ids array, cascade from attempt")
    void v004_attemptAnswers() throws SQLException {
        try (Connection c = openConnection()) {
            Fixture f = fixture(c);
            UUID exam = publishedExam(c, f);
            long mcq = insertExamQuestion(c, exam, null, "mcq", "2.00");
            long essay = insertExamQuestion(c, exam, null, "essay", "5.00");
            UUID student = createUser(c, "STUDENT");
            UUID attempt = insertAttempt(c, exam, student, 1, "now() + interval '1 hour'");

            exec(c, "INSERT INTO attempt_answers (attempt_id, exam_question_id, selected_option_ids, is_correct, score) VALUES (?, " + mcq + ", ARRAY[1,2]::bigint[], true, 2.00)", attempt);
            exec(c, "INSERT INTO attempt_answers (attempt_id, exam_question_id, answer_text) VALUES (?, " + essay + ", 'my essay')", attempt);

            // essay not graded yet: is_correct and score are NULL and it is found by the partial index query
            assertThat(count(c, "SELECT COUNT(*) FROM attempt_answers WHERE attempt_id='" + attempt + "' AND score IS NULL")).isEqualTo(1);

            // duplicate answer for same question -> 23505 (ux_answer)
            assertThatThrownBy(() -> exec(c, "INSERT INTO attempt_answers (attempt_id, exam_question_id) VALUES (?, " + mcq + ")", attempt))
                    .isInstanceOf(SQLException.class).extracting(ClassifierHolder::state).isEqualTo("23505");
            // negative score -> 23514
            assertThatThrownBy(() -> exec(c, "UPDATE attempt_answers SET score = -1 WHERE attempt_id=? AND exam_question_id=" + essay, attempt))
                    .isInstanceOf(SQLException.class).extracting(ClassifierHolder::state).isEqualTo("23514");

            // exam_question referenced by an answer cannot be deleted directly (FK) -> 23503
            assertThatThrownBy(() -> exec(c, "DELETE FROM exam_questions WHERE id=" + mcq + " AND ?::text IS NOT NULL", attempt))
                    .isInstanceOf(SQLException.class).extracting(ClassifierHolder::state).isEqualTo("23503");

            // deleting the attempt cascades to its answers
            exec(c, "DELETE FROM exam_attempts WHERE id=?", attempt);
            assertThat(count(c, "SELECT COUNT(*) FROM attempt_answers WHERE attempt_id='" + attempt + "'")).isZero();
        }
    }

    // --------------------------------------------------------------- helpers

    /** small holder so the AssertJ extracting() lambda stays terse */
    private static final class ClassifierHolder {
        static String state(Throwable t) {
            return sqlState(t);
        }
    }

    private record Fixture(UUID teacher, UUID course, UUID lesson) {
    }

    private static Fixture fixture(Connection c) throws SQLException {
        UUID teacher = createTeacher(c);
        UUID course;
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO courses (teacher_id, title, slug, grade_level, status, created_by, approved_by, published_at) " +
                        "VALUES (?, 'c', ?, 'SEC_3', 'PUBLISHED', ?, ?, now()) RETURNING id")) {
            ps.setObject(1, teacher);
            ps.setString(2, "c-" + UUID.randomUUID());
            ps.setObject(3, teacher);
            ps.setObject(4, teacher);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                course = rs.getObject(1, UUID.class);
            }
        }
        UUID section;
        try (PreparedStatement ps = c.prepareStatement("INSERT INTO course_sections (course_id, title) VALUES (?, 's') RETURNING id")) {
            ps.setObject(1, course);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                section = rs.getObject(1, UUID.class);
            }
        }
        UUID lesson;
        try (PreparedStatement ps = c.prepareStatement("INSERT INTO lessons (course_id, section_id, title, created_by) VALUES (?, ?, 'l', ?) RETURNING id")) {
            ps.setObject(1, course);
            ps.setObject(2, section);
            ps.setObject(3, teacher);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                lesson = rs.getObject(1, UUID.class);
            }
        }
        return new Fixture(teacher, course, lesson);
    }

    private static synchronized String nextPhone() {
        return "+2016" + String.format("%08d", ++phoneSeq);
    }

    private static UUID createUser(Connection c, String role) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO users (phone, password_hash, full_name, role, status) VALUES (?, 'x', 'u', ?, 'ACTIVE') RETURNING id")) {
            ps.setString(1, nextPhone());
            ps.setString(2, role);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getObject(1, UUID.class);
            }
        }
    }

    private static UUID createTeacher(Connection c) throws SQLException {
        UUID id = createUser(c, "TEACHER");
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO teacher_profiles (user_id, display_name, slug, subject) VALUES (?, 't', ?, 'x')")) {
            ps.setObject(1, id);
            ps.setString(2, "t-" + UUID.randomUUID());
            ps.executeUpdate();
        }
        return id;
    }

    private static UUID insertExam(Connection c, UUID teacher, UUID course, UUID lesson, String kind,
                                   String startsExpr, String endsExpr, Integer duration) throws SQLException {
        String sql = "INSERT INTO exams (teacher_id, course_id, lesson_id, kind, title, starts_at, ends_at, duration_min, created_by) " +
                "VALUES (?, ?, ?, ?, 'e', " + (startsExpr == null ? "NULL" : startsExpr) + ", " +
                (endsExpr == null ? "NULL" : endsExpr) + ", ?, ?) RETURNING id";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setObject(1, teacher);
            ps.setObject(2, course);
            ps.setObject(3, lesson);
            ps.setString(4, kind);
            ps.setObject(5, duration);
            ps.setObject(6, teacher);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getObject(1, UUID.class);
            }
        }
    }

    private static UUID publishedExam(Connection c, Fixture f) throws SQLException {
        UUID exam = insertExam(c, f.teacher, f.course, null, "EXAM", "now() - interval '1 hour'", "now() + interval '3 hours'", 60);
        exec(c, "UPDATE exams SET status='PUBLISHED', approved_by=created_by WHERE id=?", exam);
        return exam;
    }

    private static UUID insertQuestion(Connection c, UUID teacher, String type, String text, String marks) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO questions (teacher_id, type, text, marks, created_by) VALUES (?, ?, ?, ?::numeric, ?) RETURNING id")) {
            ps.setObject(1, teacher);
            ps.setString(2, type);
            ps.setString(3, text);
            ps.setString(4, marks);
            ps.setObject(5, teacher);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getObject(1, UUID.class);
            }
        }
    }

    private static long insertExamQuestion(Connection c, UUID exam, UUID source, String text, String marks) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO exam_questions (exam_id, source_question_id, type, text, marks) VALUES (?, ?, 'MCQ_SINGLE', ?, ?::numeric) RETURNING id")) {
            ps.setObject(1, exam);
            ps.setObject(2, source);
            ps.setString(3, text);
            ps.setString(4, marks);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private static UUID insertAttempt(Connection c, UUID exam, UUID student, int no, String deadlineExpr) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO exam_attempts (exam_id, student_id, attempt_no, deadline_at) VALUES (?, ?, ?, " + deadlineExpr + ") RETURNING id")) {
            ps.setObject(1, exam);
            ps.setObject(2, student);
            ps.setInt(3, no);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getObject(1, UUID.class);
            }
        }
    }

    private static int save(Connection c, String sql, String patch, UUID attempt, UUID student) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, patch);
            ps.setObject(2, attempt);
            ps.setObject(3, student);
            return ps.executeUpdate();
        }
    }

    private static UUID pickOne(Connection c, String sql, UUID exam) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setObject(1, exam);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getObject(1, UUID.class) : null;
            }
        }
    }

    private static void exec(Connection c, String sql, Object param) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            if (sql.contains("?")) ps.setObject(1, param);
            ps.executeUpdate();
        }
    }

    private static int count(Connection c, String sql) throws SQLException {
        try (Statement s = c.createStatement(); ResultSet rs = s.executeQuery(sql)) {
            rs.next();
            return rs.getInt(1);
        }
    }
}
