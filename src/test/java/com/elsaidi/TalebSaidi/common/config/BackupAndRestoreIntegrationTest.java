package com.elsaidi.TalebSaidi.common.config;

import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIf("isPostgres18Available")
class BackupAndRestoreIntegrationTest {

    private static Postgres18TestServer postgres;

    static boolean isPostgres18Available() {
        return Postgres18TestServer.isAvailable() && Postgres18TestServer.findLocalPg18BinDir() != null;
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

    @Test
    @DisplayName("DB-012: Full database backup (pg_dump -Fc) and restore (pg_restore) with zero data loss on PostgreSQL 18.6")
    void testBackupAndRestoreRoundTrip() throws Exception {
        Path binDir = Postgres18TestServer.findLocalPg18BinDir();
        assertThat(binDir).isNotNull();
        Path pgDump = binDir.resolve("pg_dump.exe");
        Path pgRestore = binDir.resolve("pg_restore.exe");
        assertThat(Files.isExecutable(pgDump)).isTrue();
        assertThat(Files.isExecutable(pgRestore)).isTrue();

        UUID teacherId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID examId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        String codeHash = "e".repeat(64);

        // 1. Populate source database with production entities
        try (Connection conn = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())) {
            // Teacher
            exec(conn, "INSERT INTO users (id, phone, email, password_hash, full_name, role, status) " +
                            "VALUES (?, '01088888001', 'teacher_backup@saidi.com', 'pwd_hash', 'Teacher Backup', 'TEACHER', 'ACTIVE')",
                    teacherId);
            exec(conn, "INSERT INTO teacher_profiles (user_id, display_name, slug, subject) " +
                            "VALUES (?, 'Mr Backup', 'slug-backup-1', 'PHYSICS')",
                    teacherId);

            // Student
            exec(conn, "INSERT INTO users (id, phone, email, password_hash, full_name, role, status) " +
                            "VALUES (?, '01088888002', 'student_backup@saidi.com', 'pwd_hash', 'Student Backup', 'STUDENT', 'ACTIVE')",
                    studentId);
            exec(conn, "INSERT INTO student_profiles (user_id, grade_level, governorate) " +
                            "VALUES (?, 'SEC_3', 'SOHAG')",
                    studentId);

            // Course & Section & Lesson
            exec(conn, "INSERT INTO courses (id, teacher_id, title, slug, grade_level, price_minor, currency, status, created_by) " +
                            "VALUES (?, ?, 'Physics Modern', 'slug-physics-modern', 'SEC_3', 25000, 'EGP', 'DRAFT', ?)",
                    courseId, teacherId, teacherId);

            UUID sectionId = UUID.randomUUID();
            exec(conn, "INSERT INTO course_sections (id, course_id, title, sort_order) VALUES (?, ?, 'Chapter 1', 1)",
                    sectionId, courseId);

            UUID lessonId = UUID.randomUUID();
            exec(conn, "INSERT INTO lessons (id, section_id, course_id, title, sort_order, created_by) VALUES (?, ?, ?, 'Lesson 1 Wave Particle', 1, ?)",
                    lessonId, sectionId, courseId, teacherId);

            // Activation code batch & code
            UUID batchId = UUID.randomUUID();
            exec(conn, "INSERT INTO activation_code_batches (id, teacher_id, course_id, quantity, created_by) VALUES (?, ?, ?, 10, ?)",
                    batchId, teacherId, courseId, teacherId);
            exec(conn, "INSERT INTO activation_codes (batch_id, code_hash, status) VALUES (?, ?::char(64), 'NEW')",
                    batchId, codeHash);

            // Exam & Attempt
            exec(conn, "INSERT INTO exams (id, teacher_id, course_id, kind, title, status, created_by) " +
                            "VALUES (?, ?, ?, 'HOMEWORK', 'HW Physics 1', 'DRAFT', ?)",
                    examId, teacherId, courseId, teacherId);

            exec(conn, "INSERT INTO exam_attempts (id, exam_id, student_id, attempt_no, status, deadline_at, answers_draft) " +
                            "VALUES (?, ?, ?, 1, 'IN_PROGRESS', CURRENT_TIMESTAMP + INTERVAL '2 hours', '{\"q1\": {\"o\": [1, 2], \"t\": \"quantum state\"}}'::jsonb)",
                    attemptId, examId, studentId);

            // Platform audit log
            exec(conn, "INSERT INTO audit_log (actor_id, actor_role, action, entity_type, entity_id, meta) " +
                            "VALUES (?, 'TEACHER', 'CREATE', 'EXAM', ?, '{\"title\": \"HW Physics 1\"}'::jsonb)",
                    teacherId, examId.toString());
        }

        // 2. Execute pg_dump -Fc to create binary compressed dump
        File tempDumpFile = File.createTempFile("taleb_backup_", ".dump");
        tempDumpFile.deleteOnExit();

        ProcessBuilder dumpPb = new ProcessBuilder(
                pgDump.toString(),
                "-h", postgres.getHost(),
                "-p", String.valueOf(postgres.getPort()),
                "-U", postgres.getUsername(),
                "-d", postgres.getDbName(),
                "-Fc",
                "-v",
                "-f", tempDumpFile.getAbsolutePath()
        );
        dumpPb.environment().put("PGPASSWORD", postgres.getPassword());
        dumpPb.redirectOutput(ProcessBuilder.Redirect.DISCARD);
        dumpPb.redirectError(ProcessBuilder.Redirect.DISCARD);

        Process dumpProcess = dumpPb.start();
        boolean dumpFinished = dumpProcess.waitFor(30, TimeUnit.SECONDS);
        assertThat(dumpFinished).as("pg_dump process finished in time").isTrue();
        assertThat(dumpProcess.exitValue()).as("pg_dump exited cleanly").isEqualTo(0);
        assertThat(tempDumpFile.length()).as("dump file size > 0").isGreaterThan(1000);

        // 3. Provision a clean, empty target database
        String targetDbName = "taleb_restored_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        postgres.createDatabase(targetDbName);

        try {
            // 4. Execute pg_restore to restore the dump into the clean database
            ProcessBuilder restorePb = new ProcessBuilder(
                    pgRestore.toString(),
                    "-h", postgres.getHost(),
                    "-p", String.valueOf(postgres.getPort()),
                    "-U", postgres.getUsername(),
                    "-d", targetDbName,
                    "--no-owner",
                    "--no-privileges",
                    tempDumpFile.getAbsolutePath()
            );
            restorePb.environment().put("PGPASSWORD", postgres.getPassword());
            restorePb.redirectOutput(ProcessBuilder.Redirect.DISCARD);
            restorePb.redirectError(ProcessBuilder.Redirect.DISCARD);

            Process restoreProcess = restorePb.start();
            boolean restoreFinished = restoreProcess.waitFor(30, TimeUnit.SECONDS);
            assertThat(restoreFinished).as("pg_restore process finished in time").isTrue();
            assertThat(restoreProcess.exitValue()).as("pg_restore exited cleanly").isEqualTo(0);

            // 5. Connect to the restored database and verify schema & data integrity
            String targetJdbcUrl = postgres.getJdbcUrlFor(targetDbName);
            try (Connection conn = DriverManager.getConnection(targetJdbcUrl, postgres.getUsername(), postgres.getPassword())) {
                // Assert all 30 business tables exist
                Set<String> expectedTables = Set.of(
                        "users", "student_profiles", "teacher_profiles", "teacher_staff",
                        "staff_permissions", "devices", "refresh_tokens", "otp_challenges",
                        "courses", "course_sections", "video_assets", "lessons",
                        "lesson_attachments", "learning_paths", "learning_path_courses",
                        "enrollments", "activation_code_batches", "activation_codes", "lesson_progress",
                        "questions", "question_options", "exams", "exam_questions",
                        "exam_question_options", "exam_attempts", "attempt_answers",
                        "content_reviews", "notifications", "audit_log", "shedlock"
                );

                List<String> restoredTables = new ArrayList<>();
                try (Statement stmt = conn.createStatement();
                     ResultSet rs = stmt.executeQuery(
                             "SELECT table_name FROM information_schema.tables WHERE table_schema = 'public' AND table_type = 'BASE TABLE'")) {
                    while (rs.next()) {
                        restoredTables.add(rs.getString("table_name"));
                    }
                }
                assertThat(restoredTables).containsAll(expectedTables);

                // Assert Flyway schema history is intact (V001..V021)
                try (Statement stmt = conn.createStatement();
                     ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM flyway_schema_history WHERE success = TRUE")) {
                    assertThat(rs.next()).isTrue();
                    assertThat(rs.getInt(1)).isEqualTo(21);
                }

                // Assert row counts and data fidelity
                assertThat(queryCount(conn, "users")).isGreaterThanOrEqualTo(2);
                assertThat(queryCount(conn, "teacher_profiles")).isGreaterThanOrEqualTo(1);
                assertThat(queryCount(conn, "student_profiles")).isGreaterThanOrEqualTo(1);
                assertThat(queryCount(conn, "courses")).isGreaterThanOrEqualTo(1);
                assertThat(queryCount(conn, "activation_codes")).isGreaterThanOrEqualTo(1);
                assertThat(queryCount(conn, "exam_attempts")).isGreaterThanOrEqualTo(1);
                assertThat(queryCount(conn, "audit_log")).isGreaterThanOrEqualTo(1);

                // Assert JSONB column and UUID fidelity on restored attempt
                try (PreparedStatement ps = conn.prepareStatement("SELECT answers_draft, status FROM exam_attempts WHERE id = ?")) {
                    ps.setObject(1, attemptId);
                    try (ResultSet rs = ps.executeQuery()) {
                        assertThat(rs.next()).isTrue();
                        assertThat(rs.getString("status")).isEqualTo("IN_PROGRESS");
                        assertThat(rs.getString("answers_draft")).contains("quantum state");
                    }
                }

                // Assert BR-08 constraint active on restored DB
                UUID secondAttemptId = UUID.randomUUID();
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO exam_attempts (id, exam_id, student_id, attempt_no, status, deadline_at) " +
                                "VALUES (?, ?, ?, 2, 'IN_PROGRESS', CURRENT_TIMESTAMP + INTERVAL '1 hour')")) {
                    ps.setObject(1, secondAttemptId);
                    ps.setObject(2, examId);
                    ps.setObject(3, studentId);
                    ps.executeUpdate();
                    org.junit.jupiter.api.Assertions.fail("Expected unique constraint violation on BR-08 in restored database");
                } catch (SQLException e) {
                    assertThat(e.getSQLState()).isEqualTo("23505");
                }
            }
        } finally {
            postgres.dropDatabase(targetDbName);
            Files.deleteIfExists(tempDumpFile.toPath());
        }
    }

    private int queryCount(Connection conn, String table) throws SQLException {
        try (Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM " + table)) {
            assertThat(rs.next()).isTrue();
            return rs.getInt(1);
        }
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
