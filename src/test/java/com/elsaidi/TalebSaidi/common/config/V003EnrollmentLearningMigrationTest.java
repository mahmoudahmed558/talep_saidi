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
class V003EnrollmentLearningMigrationTest {

    private static Postgres18TestServer postgres;

    @BeforeAll
    static void setUpDatabase() {
        postgres = Postgres18TestServer.start();
        Flyway flyway = Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .target("003")
                .validateOnMigrate(true)
                .cleanDisabled(true)
                .outOfOrder(false)
                .load();

        MigrateResult result = flyway.migrate();
        assertThat(result.success).isTrue();
        assertThat(result.targetSchemaVersion).isEqualTo("003");
        flyway.validate();
    }

    @AfterAll
    static void tearDownDatabase() {
        if (postgres != null) {
            postgres.close();
        }
    }

    private Connection openConnection() throws SQLException {
        return DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }

    @Test
    @Order(1)
    @DisplayName("V003 should create all 4 enrollment/learning tables and all required indexes on PostgreSQL 18")
    void v003_shouldCreateAllEnrollmentAndLearningTablesAndIndexes() throws SQLException {
        List<String> expectedTables = List.of(
                "enrollments", "activation_code_batches", "activation_codes", "lesson_progress"
        );
        List<String> expectedIndexes = List.of(
                "ux_enrollment", "ix_enroll_course",
                "ix_batches_teacher",
                "ux_activation_code_hash", "ix_codes_batch",
                "ix_progress_lesson"
        );

        try (Connection conn = openConnection(); Statement stmt = conn.createStatement()) {
            Set<String> tables = new HashSet<>();
            try (ResultSet rs = stmt.executeQuery(
                    "SELECT table_name FROM information_schema.tables WHERE table_schema = 'public'")) {
                while (rs.next()) {
                    tables.add(rs.getString(1));
                }
            }
            assertThat(tables).containsAll(expectedTables);

            Set<String> indexes = new HashSet<>();
            try (ResultSet rs = stmt.executeQuery(
                    "SELECT indexname FROM pg_indexes WHERE schemaname = 'public'")) {
                while (rs.next()) {
                    indexes.add(rs.getString(1));
                }
            }
            assertThat(indexes).containsAll(expectedIndexes);
        }
    }

    @Test
    @Order(2)
    @DisplayName("Activation code batch/course linkage, unique HMAC digest, and ck_code_used invariant must be enforced")
    void v003_activationCodes_shouldEnforceBatchCourseLinkageUniqueDigestAndUsedInvariant() throws SQLException {
        try (Connection conn = openConnection()) {
            UUID teacher = createTeacher(conn, "+201500000001", "أ/ محمود الفيزياء", "t-v003-1", "Physics");
            UUID student = createUser(conn, "+201500000002", "طالب مشترك", "STUDENT");
            UUID course = createCourse(conn, teacher, "فيزياء الفصل الثاني", "phys-ch2");

            UUID batchId = createBatch(conn, teacher, course, 100, "interval '30 days'", "دفعة سنتر أسيوط");
            String digest1 = "1".repeat(64);
            long codeId = insertCode(conn, batchId, digest1);
            assertThat(codeId).isPositive();

            // Verify code -> batch -> course -> teacher linkage query
            try (PreparedStatement ps = conn.prepareStatement("""
                    SELECT ac.id, ac.status, b.course_id, b.teacher_id
                    FROM activation_codes ac
                    JOIN activation_code_batches b ON b.id = ac.batch_id
                    WHERE ac.code_hash = ?
                    """)) {
                ps.setString(1, digest1);
                try (ResultSet rs = ps.executeQuery()) {
                    assertThat(rs.next()).isTrue();
                    assertThat(rs.getString("status")).isEqualTo("NEW");
                    assertThat(rs.getObject("course_id", UUID.class)).isEqualTo(course);
                    assertThat(rs.getObject("teacher_id", UUID.class)).isEqualTo(teacher);
                }
            }

            // Duplicate code_hash MUST fail with 23505 (ux_activation_code_hash)
            assertThatThrownBy(() -> insertCode(conn, batchId, digest1))
                    .isInstanceOf(SQLException.class)
                    .extracting(ex -> ((SQLException) ex).getSQLState())
                    .isEqualTo("23505");

            // ck_code_used: status = 'USED' with used_by = NULL MUST fail with 23514
            assertThatThrownBy(() -> {
                try (PreparedStatement ps = conn.prepareStatement(
                        "UPDATE activation_codes SET status = 'USED', used_by = NULL WHERE id = ?")) {
                    ps.setLong(1, codeId);
                    ps.executeUpdate();
                }
            }).isInstanceOf(SQLException.class)
              .extracting(ex -> ((SQLException) ex).getSQLState())
              .isEqualTo("23514");

            // ck_code_used: status = 'NEW' with used_by IS NOT NULL MUST fail with 23514
            assertThatThrownBy(() -> {
                try (PreparedStatement ps = conn.prepareStatement(
                        "UPDATE activation_codes SET status = 'NEW', used_by = ? WHERE id = ?")) {
                    ps.setObject(1, student);
                    ps.setLong(2, codeId);
                    ps.executeUpdate();
                }
            }).isInstanceOf(SQLException.class)
              .extracting(ex -> ((SQLException) ex).getSQLState())
              .isEqualTo("23514");

            // Batch quantity outside 1..10000 MUST fail with 23514
            assertThatThrownBy(() -> createBatch(conn, teacher, course, 0, "interval '1 day'", "دفعة صفرية"))
                    .isInstanceOf(SQLException.class)
                    .extracting(ex -> ((SQLException) ex).getSQLState())
                    .isEqualTo("23514");
            assertThatThrownBy(() -> createBatch(conn, teacher, course, 10001, "interval '1 day'", "دفعة فوق الحد"))
                    .isInstanceOf(SQLException.class)
                    .extracting(ex -> ((SQLException) ex).getSQLState())
                    .isEqualTo("23514");
        }
    }

    @Test
    @Order(3)
    @DisplayName("BR-05 Atomic Redemption Concurrency: 10 simultaneous threads redeeming the same code must produce exactly 1 winner and 1 enrollment")
    void v003_br05_atomicRedemptionConcurrency_shouldAllowExactlyOneWinner() throws Exception {
        UUID teacher;
        UUID course;
        String sharedCodeHash = "a".repeat(64);
        String expiredCodeHash = "e".repeat(64);
        int threadCount = 10;
        List<UUID> students = new ArrayList<>(threadCount);

        try (Connection conn = openConnection()) {
            teacher = createTeacher(conn, "+201510000001", "أ/ طارق الكيمياء", "t-v003-race", "Chemistry");
            course = createCourse(conn, teacher, "الكيمياء العضوية", "organic-chem");

            UUID validBatch = createBatch(conn, teacher, course, 10, "interval '7 days'", "دفعة صالحة");
            insertCode(conn, validBatch, sharedCodeHash);

            UUID expiredBatch = createBatch(conn, teacher, course, 5, "- interval '1 hour'", "دفعة منتهية");
            insertCode(conn, expiredBatch, expiredCodeHash);

            for (int i = 0; i < threadCount; i++) {
                students.add(createUser(conn, "+2015199900" + String.format("%02d", i), "طالب متنافس " + i, "STUDENT"));
            }

            // Expired batch code MUST NOT be redeemable (affectedRows == 0)
            try (PreparedStatement ps = conn.prepareStatement(ATOMIC_REDEEM_SQL)) {
                ps.setObject(1, students.get(0));
                ps.setString(2, expiredCodeHash);
                assertThat(ps.executeUpdate()).isZero();
            }
        }

        // Launch 10 concurrent threads attempting to redeem sharedCodeHash at the exact same instant
        ExecutorService pool = Executors.newFixedThreadPool(threadCount);
        CountDownLatch readyLatch = new CountDownLatch(threadCount);
        CountDownLatch startGun = new CountDownLatch(1);
        AtomicInteger winners = new AtomicInteger(0);
        AtomicInteger losers = new AtomicInteger(0);

        List<Future<Void>> futures = new ArrayList<>(threadCount);
        for (int i = 0; i < threadCount; i++) {
            final UUID studentId = students.get(i);
            futures.add(pool.submit((Callable<Void>) () -> {
                try (Connection txConn = openConnection()) {
                    txConn.setAutoCommit(false);
                    readyLatch.countDown();
                    startGun.await(10, TimeUnit.SECONDS);

                    int updated;
                    try (PreparedStatement ps = txConn.prepareStatement(ATOMIC_REDEEM_SQL)) {
                        ps.setObject(1, studentId);
                        ps.setString(2, sharedCodeHash);
                        updated = ps.executeUpdate();
                    }

                    if (updated == 1) {
                        try (PreparedStatement enrollPs = txConn.prepareStatement(
                                "INSERT INTO enrollments (student_id, course_id, source, status) VALUES (?, ?, 'CODE', 'ACTIVE')")) {
                            enrollPs.setObject(1, studentId);
                            enrollPs.setObject(2, course);
                            enrollPs.executeUpdate();
                        }
                        txConn.commit();
                        winners.incrementAndGet();
                    } else {
                        txConn.rollback();
                        losers.incrementAndGet();
                    }
                }
                return null;
            }));
        }

        assertThat(readyLatch.await(10, TimeUnit.SECONDS)).isTrue();
        startGun.countDown();
        for (Future<Void> f : futures) {
            f.get(15, TimeUnit.SECONDS);
        }
        pool.shutdown();

        assertThat(winners.get()).isEqualTo(1);
        assertThat(losers.get()).isEqualTo(threadCount - 1);
    }

    @Test
    @Order(4)
    @DisplayName("Enrollments & Lesson Progress: should prevent duplicate enrollment, support multi-teacher student enrollment, soft-delete states, and progress tracking")
    void v003_enrollmentsAndLessonProgress_shouldEnforceUniquenessAndProgressConstraints() throws SQLException {
        try (Connection conn = openConnection()) {
            UUID teacherA = createTeacher(conn, "+201520000001", "أ/ مدرس أول", "t-v003-a", "Math");
            UUID teacherB = createTeacher(conn, "+201520000002", "أ/ مدرس ثاني", "t-v003-b", "English");
            UUID student = createUser(conn, "+201520000003", "طالب مشترك عند أستاذين", "STUDENT");

            UUID courseA = createCourse(conn, teacherA, "تفاضل وتكامل", "calc-sec3");
            UUID courseB = createCourse(conn, teacherB, "لغة إنجليزية", "eng-sec3");
            UUID lessonA1 = createSectionAndLesson(conn, courseA, teacherA);

            // Student enrolls in Teacher A's course AND Teacher B's course with one account (PRD-002)
            insertEnrollment(conn, student, courseA, "CODE");
            insertEnrollment(conn, student, courseB, "MANUAL");

            // Duplicate enrollment in Course A MUST fail with 23505 (ux_enrollment)
            assertThatThrownBy(() -> insertEnrollment(conn, student, courseA, "CODE"))
                    .isInstanceOf(SQLException.class)
                    .extracting(ex -> ((SQLException) ex).getSQLState())
                    .isEqualTo("23505");

            // Soft-delete / state transition on enrollment (SUSPENDED / EXPIRED)
            try (PreparedStatement ps = conn.prepareStatement(
                    "UPDATE enrollments SET status = 'SUSPENDED' WHERE student_id = ? AND course_id = ?")) {
                ps.setObject(1, student);
                ps.setObject(2, courseB);
                assertThat(ps.executeUpdate()).isEqualTo(1);
            }

            // Track lesson_progress (composite PK student_id + lesson_id)
            try (PreparedStatement ps = conn.prepareStatement("""
                    INSERT INTO lesson_progress (student_id, lesson_id, last_position_sec, watched_sec, views_used, completed_at)
                    VALUES (?, ?, 1200, 1500, 1, now())
                    """)) {
                ps.setObject(1, student);
                ps.setObject(2, lessonA1);
                assertThat(ps.executeUpdate()).isEqualTo(1);
            }

            // Negative watched_sec MUST fail with 23514 (ck_progress_watched)
            assertThatThrownBy(() -> {
                try (PreparedStatement ps = conn.prepareStatement(
                        "UPDATE lesson_progress SET watched_sec = -10 WHERE student_id = ? AND lesson_id = ?")) {
                    ps.setObject(1, student);
                    ps.setObject(2, lessonA1);
                    ps.executeUpdate();
                }
            }).isInstanceOf(SQLException.class)
              .extracting(ex -> ((SQLException) ex).getSQLState())
              .isEqualTo("23514");
        }
    }

    private static final String ATOMIC_REDEEM_SQL = """
            UPDATE activation_codes
               SET status = 'USED', used_by = ?, used_at = now()
             WHERE code_hash = ?
               AND status = 'NEW'
               AND batch_id IN (
                   SELECT id FROM activation_code_batches
                    WHERE (expires_at IS NULL OR expires_at > now())
               )
            """;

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

    private static UUID createTeacher(Connection conn, String phone, String displayName, String slug, String subject) throws SQLException {
        UUID userId = createUser(conn, phone, displayName, "TEACHER");
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO teacher_profiles (user_id, display_name, slug, subject) VALUES (?, ?, ?, ?)")) {
            ps.setObject(1, userId);
            ps.setString(2, displayName);
            ps.setString(3, slug);
            ps.setString(4, subject);
            ps.executeUpdate();
        }
        return userId;
    }

    private static UUID createCourse(Connection conn, UUID teacherId, String title, String slug) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO courses (teacher_id, title, slug, grade_level, price_minor, status, created_by, approved_by, published_at) " +
                        "VALUES (?, ?, ?, 'SEC_3', 20000, 'PUBLISHED', ?, ?, now()) RETURNING id")) {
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

    private static UUID createSectionAndLesson(Connection conn, UUID courseId, UUID teacherId) throws SQLException {
        UUID sectionId;
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO course_sections (course_id, title, sort_order) VALUES (?, 'الوحدة الأولى', 1) RETURNING id")) {
            ps.setObject(1, courseId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                sectionId = rs.getObject(1, UUID.class);
            }
        }
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO lessons (course_id, section_id, title, sort_order, status, created_by, reviewed_by, published_at) " +
                        "VALUES (?, ?, 'الدرس الأول', 1, 'PUBLISHED', ?, ?, now()) RETURNING id")) {
            ps.setObject(1, courseId);
            ps.setObject(2, sectionId);
            ps.setObject(3, teacherId);
            ps.setObject(4, teacherId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getObject(1, UUID.class);
            }
        }
    }

    private static UUID createBatch(Connection conn, UUID teacherId, UUID courseId, int quantity, String expiryIntervalExpr, String note) throws SQLException {
        String sql = "INSERT INTO activation_code_batches (teacher_id, course_id, quantity, expires_at, note, created_by) " +
                "VALUES (?, ?, ?, now() + " + expiryIntervalExpr + ", ?, ?) RETURNING id";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setObject(1, teacherId);
            ps.setObject(2, courseId);
            ps.setInt(3, quantity);
            ps.setString(4, note);
            ps.setObject(5, teacherId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getObject(1, UUID.class);
            }
        }
    }

    private static long insertCode(Connection conn, UUID batchId, String codeHash) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO activation_codes (batch_id, code_hash) VALUES (?, ?) RETURNING id")) {
            ps.setObject(1, batchId);
            ps.setString(2, codeHash);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private static void insertEnrollment(Connection conn, UUID studentId, UUID courseId, String source) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO enrollments (student_id, course_id, source) VALUES (?, ?, ?)")) {
            ps.setObject(1, studentId);
            ps.setObject(2, courseId);
            ps.setString(3, source);
            ps.executeUpdate();
        }
    }
}
