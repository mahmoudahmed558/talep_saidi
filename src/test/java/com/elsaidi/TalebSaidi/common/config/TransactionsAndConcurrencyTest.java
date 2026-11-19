package com.elsaidi.TalebSaidi.common.config;

import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIf("isPostgres18Available")
class TransactionsAndConcurrencyTest {

    private static Postgres18TestServer postgres;

    static boolean isPostgres18Available() {
        return Postgres18TestServer.isAvailable();
    }

    @BeforeAll
    static void setUp() {
        postgres = Postgres18TestServer.start();
        Flyway flyway = Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .baselineOnMigrate(true)
                .baselineVersion("0")
                .validateOnMigrate(true)
                .cleanDisabled(true)
                .load();
        flyway.migrate();
    }

    @AfterAll
    static void tearDown() {
        if (postgres != null) {
            postgres.close();
        }
    }

    private Connection newConnection() throws SQLException {
        return DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }

    @Test
    @DisplayName("DB-010 Pattern 1: 10 concurrent threads redeeming the same code - exactly 1 wins, 9 receive 0 rows")
    void testAtomicCodeRedemption_10ConcurrentThreads() throws Exception {
        UUID teacherId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        insertTeacherAndCourse(teacherId, courseId);

        UUID batchId = UUID.randomUUID();
        String codeHash = "c".repeat(64);
        try (Connection conn = newConnection()) {
            exec(conn, "INSERT INTO activation_code_batches (id, teacher_id, course_id, quantity, created_by) VALUES (?, ?, ?, 1, ?)",
                    batchId, teacherId, courseId, teacherId);
            exec(conn, "INSERT INTO activation_codes (batch_id, code_hash, status) VALUES (?, ?::char(64), 'NEW')",
                    batchId, codeHash);
        }

        int threadCount = 10;
        List<UUID> studentIds = new ArrayList<>();
        for (int i = 0; i < threadCount; i++) {
            UUID studentId = UUID.randomUUID();
            studentIds.add(studentId);
            insertStudent(studentId, "01000000" + String.format("%03d", i));
        }

        ExecutorService pool = Executors.newFixedThreadPool(threadCount);
        CountDownLatch readyLatch = new CountDownLatch(threadCount);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(threadCount);

        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger zeroUpdateCount = new AtomicInteger(0);
        List<UUID> winningStudent = Collections.synchronizedList(new ArrayList<>());

        for (int i = 0; i < threadCount; i++) {
            final UUID studentId = studentIds.get(i);
            pool.submit(() -> {
                readyLatch.countDown();
                try {
                    startLatch.await();
                    try (Connection conn = newConnection();
                         PreparedStatement ps = conn.prepareStatement(
                                 "UPDATE activation_codes " +
                                         "SET status = 'USED', used_by = ?, used_at = CURRENT_TIMESTAMP " +
                                         "WHERE code_hash = ?::char(64) AND status = 'NEW'")) {
                        ps.setObject(1, studentId);
                        ps.setString(2, codeHash);
                        int affected = ps.executeUpdate();
                        if (affected == 1) {
                            successCount.incrementAndGet();
                            winningStudent.add(studentId);
                        } else {
                            zeroUpdateCount.incrementAndGet();
                        }
                    }
                } catch (Exception e) {
                    e.printStackTrace();
                } finally {
                    doneLatch.countDown();
                }
            });
        }

        readyLatch.await(5, TimeUnit.SECONDS);
        startLatch.countDown();
        boolean completed = doneLatch.await(10, TimeUnit.SECONDS);
        pool.shutdown();

        assertThat(completed).isTrue();
        assertThat(successCount.get()).isEqualTo(1);
        assertThat(zeroUpdateCount.get()).isEqualTo(9);
        assertThat(winningStudent).hasSize(1);

        try (Connection conn = newConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT status, used_by, used_at FROM activation_codes WHERE code_hash = ?::char(64)")) {
            ps.setString(1, codeHash);
            try (ResultSet rs = ps.executeQuery()) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getString("status")).isEqualTo("USED");
                assertThat(rs.getObject("used_by", UUID.class)).isEqualTo(winningStudent.get(0));
                assertThat(rs.getTimestamp("used_at")).isNotNull();
            }
        }
    }

    @Test
    @DisplayName("DB-010 Pattern 2: Conditional exam autosave succeeds within grace period (deadline + 5s)")
    void testExamAutosave_conditionalWithinGracePeriod_succeeds() throws Exception {
        UUID teacherId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        insertTeacherAndCourse(teacherId, courseId);

        UUID examId = insertExam(teacherId, courseId);
        UUID studentId = UUID.randomUUID();
        insertStudent(studentId, "01011111001");

        UUID attemptId = UUID.randomUUID();
        try (Connection conn = newConnection()) {
            exec(conn, "INSERT INTO exam_attempts (id, exam_id, student_id, attempt_no, status, deadline_at, answers_draft) " +
                            "VALUES (?, ?, ?, 1, 'IN_PROGRESS', CURRENT_TIMESTAMP + INTERVAL '1 hour', '{}'::jsonb)",
                    attemptId, examId, studentId);

            String patchSql = "UPDATE exam_attempts " +
                    "SET answers_draft = answers_draft || ?::jsonb, last_seen_at = CURRENT_TIMESTAMP " +
                    "WHERE id = ? AND status = 'IN_PROGRESS' AND CURRENT_TIMESTAMP <= deadline_at + INTERVAL '5 seconds'";
            try (PreparedStatement ps = conn.prepareStatement(patchSql)) {
                ps.setString(1, "{\"q1\": {\"o\": [1], \"t\": \"answer A\"}}");
                ps.setObject(2, attemptId);
                int affected = ps.executeUpdate();
                assertThat(affected).isEqualTo(1);
            }

            try (PreparedStatement ps = conn.prepareStatement("SELECT answers_draft FROM exam_attempts WHERE id = ?")) {
                ps.setObject(1, attemptId);
                try (ResultSet rs = ps.executeQuery()) {
                    assertThat(rs.next()).isTrue();
                    String draft = rs.getString("answers_draft");
                    assertThat(draft).contains("answer A");
                }
            }
        }
    }

    @Test
    @DisplayName("DB-010 Pattern 2: Conditional exam autosave rejected when expired past grace period")
    void testExamAutosave_rejectedWhenExpiredPastGracePeriod() throws Exception {
        UUID teacherId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        insertTeacherAndCourse(teacherId, courseId);

        UUID examId = insertExam(teacherId, courseId);
        UUID studentId = UUID.randomUUID();
        insertStudent(studentId, "01011111002");

        UUID attemptId = UUID.randomUUID();
        try (Connection conn = newConnection()) {
            exec(conn, "INSERT INTO exam_attempts (id, exam_id, student_id, attempt_no, status, deadline_at, answers_draft) " +
                            "VALUES (?, ?, ?, 1, 'IN_PROGRESS', CURRENT_TIMESTAMP - INTERVAL '10 seconds', '{\"q1\": \"initial\"}'::jsonb)",
                    attemptId, examId, studentId);

            String patchSql = "UPDATE exam_attempts " +
                    "SET answers_draft = answers_draft || ?::jsonb, last_seen_at = CURRENT_TIMESTAMP " +
                    "WHERE id = ? AND status = 'IN_PROGRESS' AND CURRENT_TIMESTAMP <= deadline_at + INTERVAL '5 seconds'";
            try (PreparedStatement ps = conn.prepareStatement(patchSql)) {
                ps.setString(1, "{\"q1\": \"tampered\"}");
                ps.setObject(2, attemptId);
                int affected = ps.executeUpdate();
                assertThat(affected).isEqualTo(0);
            }

            try (PreparedStatement ps = conn.prepareStatement("SELECT answers_draft FROM exam_attempts WHERE id = ?")) {
                ps.setObject(1, attemptId);
                try (ResultSet rs = ps.executeQuery()) {
                    assertThat(rs.next()).isTrue();
                    String draft = rs.getString("answers_draft");
                    assertThat(draft).contains("initial");
                    assertThat(draft).doesNotContain("tampered");
                }
            }
        }
    }

    @Test
    @DisplayName("DB-010 Pattern 2: Conditional exam autosave rejected when attempt already graded or submitted")
    void testExamAutosave_rejectedWhenAttemptAlreadyGraded() throws Exception {
        UUID teacherId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        insertTeacherAndCourse(teacherId, courseId);

        UUID examId = insertExam(teacherId, courseId);
        UUID studentId = UUID.randomUUID();
        insertStudent(studentId, "01011111003");

        UUID attemptId = UUID.randomUUID();
        try (Connection conn = newConnection()) {
            exec(conn, "INSERT INTO exam_attempts (id, exam_id, student_id, attempt_no, status, submit_reason, submitted_at, deadline_at, answers_draft) " +
                            "VALUES (?, ?, ?, 1, 'GRADED', 'STUDENT', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP + INTERVAL '1 hour', '{\"q1\": \"final\"}'::jsonb)",
                    attemptId, examId, studentId);

            String patchSql = "UPDATE exam_attempts " +
                    "SET answers_draft = answers_draft || ?::jsonb, last_seen_at = CURRENT_TIMESTAMP " +
                    "WHERE id = ? AND status = 'IN_PROGRESS' AND CURRENT_TIMESTAMP <= deadline_at + INTERVAL '5 seconds'";
            try (PreparedStatement ps = conn.prepareStatement(patchSql)) {
                ps.setString(1, "{\"q1\": \"tampered\"}");
                ps.setObject(2, attemptId);
                int affected = ps.executeUpdate();
                assertThat(affected).isEqualTo(0);
            }
        }
    }

    @Test
    @DisplayName("DB-010 Pattern 3: Auto-submit scheduler with FOR UPDATE SKIP LOCKED across concurrent workers")
    void testForUpdateSkipLocked_concurrentWorkers() throws Exception {
        UUID teacherId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        insertTeacherAndCourse(teacherId, courseId);

        UUID examId = insertExam(teacherId, courseId);
        List<UUID> attemptIds = new ArrayList<>();
        try (Connection conn = newConnection()) {
            for (int i = 0; i < 5; i++) {
                UUID studentId = UUID.randomUUID();
                insertStudent(studentId, "01022222" + String.format("%03d", i));
                UUID attId = UUID.randomUUID();
                attemptIds.add(attId);
                exec(conn, "INSERT INTO exam_attempts (id, exam_id, student_id, attempt_no, status, deadline_at) " +
                                "VALUES (?, ?, ?, 1, 'IN_PROGRESS', CURRENT_TIMESTAMP - INTERVAL '1 minute')",
                        attId, examId, studentId);
            }
        }

        CountDownLatch worker1LockedLatch = new CountDownLatch(1);
        CountDownLatch worker2DoneLatch = new CountDownLatch(1);
        List<UUID> worker1Batch = new ArrayList<>();
        List<UUID> worker2Batch = new ArrayList<>();

        Thread worker1 = new Thread(() -> {
            try (Connection conn = newConnection()) {
                conn.setAutoCommit(false);
                String sql = "SELECT id FROM exam_attempts " +
                        "WHERE status = 'IN_PROGRESS' AND deadline_at + INTERVAL '5 seconds' < CURRENT_TIMESTAMP " +
                        "ORDER BY deadline_at ASC " +
                        "LIMIT 3 " +
                        "FOR UPDATE SKIP LOCKED";
                try (PreparedStatement ps = conn.prepareStatement(sql);
                     ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        worker1Batch.add(rs.getObject("id", UUID.class));
                    }
                }
                worker1LockedLatch.countDown();
                worker2DoneLatch.await(10, TimeUnit.SECONDS);
                conn.commit();
            } catch (Exception e) {
                e.printStackTrace();
            }
        });

        Thread worker2 = new Thread(() -> {
            try {
                worker1LockedLatch.await(5, TimeUnit.SECONDS);
                try (Connection conn = newConnection()) {
                    conn.setAutoCommit(false);
                    String sql = "SELECT id FROM exam_attempts " +
                            "WHERE status = 'IN_PROGRESS' AND deadline_at + INTERVAL '5 seconds' < CURRENT_TIMESTAMP " +
                            "ORDER BY deadline_at ASC " +
                            "LIMIT 3 " +
                            "FOR UPDATE SKIP LOCKED";
                    try (PreparedStatement ps = conn.prepareStatement(sql);
                         ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            worker2Batch.add(rs.getObject("id", UUID.class));
                        }
                    }
                    conn.commit();
                }
            } catch (Exception e) {
                e.printStackTrace();
            } finally {
                worker2DoneLatch.countDown();
            }
        });

        worker1.start();
        worker2.start();

        worker1.join(10000);
        worker2.join(10000);

        assertThat(worker1Batch).hasSize(3);
        assertThat(worker2Batch).hasSize(2);

        Set<UUID> intersection = new HashSet<>(worker1Batch);
        intersection.retainAll(worker2Batch);
        assertThat(intersection).isEmpty();

        Set<UUID> allFetched = new HashSet<>(worker1Batch);
        allFetched.addAll(worker2Batch);
        assertThat(allFetched).containsExactlyInAnyOrderElementsOf(attemptIds);
    }

    @Test
    @DisplayName("DB-010 Pattern 4: BR-08 single active attempt enforced and constraint violation triggers transaction rollback")
    void testBR08_andConstraintRollback() throws Exception {
        UUID teacherId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        insertTeacherAndCourse(teacherId, courseId);

        UUID examId = insertExam(teacherId, courseId);
        UUID studentId = UUID.randomUUID();
        insertStudent(studentId, "01033333001");

        UUID attempt1Id = UUID.randomUUID();
        try (Connection conn = newConnection()) {
            exec(conn, "INSERT INTO exam_attempts (id, exam_id, student_id, attempt_no, status, deadline_at) " +
                            "VALUES (?, ?, ?, 1, 'IN_PROGRESS', CURRENT_TIMESTAMP + INTERVAL '1 hour')",
                    attempt1Id, examId, studentId);
        }

        UUID attempt2Id = UUID.randomUUID();
        try (Connection conn = newConnection()) {
            conn.setAutoCommit(false);
            try {
                String sql = "INSERT INTO exam_attempts (id, exam_id, student_id, attempt_no, status, deadline_at) " +
                        "VALUES (?, ?, ?, 2, 'IN_PROGRESS', CURRENT_TIMESTAMP + INTERVAL '1 hour')";
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setObject(1, attempt2Id);
                    ps.setObject(2, examId);
                    ps.setObject(3, studentId);
                    ps.executeUpdate();
                }
                conn.commit();
            } catch (SQLException e) {
                conn.rollback();
                assertThat(e.getSQLState()).isEqualTo("23505"); // unique_violation
            }
        }

        try (Connection conn = newConnection();
             PreparedStatement ps = conn.prepareStatement("SELECT COUNT(*) FROM exam_attempts WHERE exam_id = ? AND student_id = ?")) {
            ps.setObject(1, examId);
            ps.setObject(2, studentId);
            try (ResultSet rs = ps.executeQuery()) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getInt(1)).isEqualTo(1);
            }
        }
    }

    // --- Helper Methods ---

    private void insertTeacherAndCourse(UUID teacherId, UUID courseId) throws SQLException {
        try (Connection conn = newConnection()) {
            exec(conn, "INSERT INTO users (id, phone, email, password_hash, full_name, role, status) " +
                            "VALUES (?, '01099999" + UUID.randomUUID().toString().substring(0, 3) + "', ?, 'hash', 'Teacher Concurrency', 'TEACHER', 'ACTIVE')",
                    teacherId, "teacher_" + UUID.randomUUID() + "@saidi.com");
            exec(conn, "INSERT INTO teacher_profiles (user_id, display_name, slug, subject) VALUES (?, 'Mr Concurrency', ?, 'MATH')",
                    teacherId, "slug-" + UUID.randomUUID().toString().substring(0, 8));
            exec(conn, "INSERT INTO courses (id, teacher_id, title, slug, grade_level, price_minor, currency, status, created_by) " +
                            "VALUES (?, ?, 'Calculus 101', ?, 'SEC_3', 10000, 'EGP', 'DRAFT', ?)",
                    courseId, teacherId, "course-" + UUID.randomUUID().toString().substring(0, 8), teacherId);
        }
    }

    private void insertStudent(UUID studentId, String phone) throws SQLException {
        try (Connection conn = newConnection()) {
            exec(conn, "INSERT INTO users (id, phone, email, password_hash, full_name, role, status) " +
                            "VALUES (?, ?, ?, 'hash', 'Student Name', 'STUDENT', 'ACTIVE')",
                    studentId, phone, "student_" + UUID.randomUUID() + "@saidi.com");
            exec(conn, "INSERT INTO student_profiles (user_id, grade_level, governorate) VALUES (?, 'SEC_3', 'ASSIUT')",
                    studentId);
        }
    }

    private UUID insertExam(UUID teacherId, UUID courseId) throws SQLException {
        UUID examId = UUID.randomUUID();
        try (Connection conn = newConnection()) {
            exec(conn, "INSERT INTO exams (id, teacher_id, course_id, kind, title, status, created_by) " +
                            "VALUES (?, ?, ?, 'HOMEWORK', 'Practice HW', 'DRAFT', ?)",
                    examId, teacherId, courseId, teacherId);
        }
        return examId;
    }

    private void exec(Connection conn, String sql, Object... params) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) {
                ps.setObject(i + 1, params[i]);
            }
            ps.executeUpdate();
        }
    }
}
