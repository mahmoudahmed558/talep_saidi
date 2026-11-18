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
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@EnabledIf("com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer#isAvailable")
class V005PlatformMigrationTest {

    private static Postgres18TestServer postgres;

    @BeforeAll
    static void setUpDatabase() {
        postgres = Postgres18TestServer.start();
        Flyway flyway = Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .target("005")
                .validateOnMigrate(true)
                .cleanDisabled(true)
                .outOfOrder(false)
                .load();

        MigrateResult result = flyway.migrate();
        assertThat(result.success).isTrue();
        assertThat(result.targetSchemaVersion).isEqualTo("005");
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
    @DisplayName("V005 should create all 4 platform tables (content_reviews, notifications, audit_log, shedlock) and all required indexes")
    void v005_shouldCreateAllPlatformTablesAndIndexes() throws SQLException {
        List<String> expectedTables = List.of(
                "content_reviews", "notifications", "audit_log", "shedlock"
        );
        List<String> expectedIndexes = List.of(
                "ix_reviews_entity",
                "ix_notif_user", "ix_notif_unread",
                "ix_audit_actor", "ix_audit_entity"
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
    @DisplayName("content_reviews: should record submit/reject/approve workflow history and reject invalid entity_type or action")
    void v005_contentReviews_shouldTrackWorkflowAndEnforceCheckConstraints() throws SQLException {
        try (Connection conn = openConnection()) {
            UUID teacher = createUser(conn, "+201700000001", "أ/ محمود المراجع", "TEACHER");
            UUID moderator = createUser(conn, "+201700000002", "مساعد المحتوى", "MODERATOR");
            UUID lessonEntityId = UUID.randomUUID();

            insertReview(conn, "LESSON", lessonEntityId, "SUBMIT", moderator, "جاهز للمراجعة");
            insertReview(conn, "LESSON", lessonEntityId, "REJECT", teacher, "يرجى إضافة ملف الواجب");
            insertReview(conn, "LESSON", lessonEntityId, "SUBMIT", moderator, "تم إرفاق ملف الواجب");
            insertReview(conn, "LESSON", lessonEntityId, "APPROVE", teacher, "ممتاز، معتمد للنشر");

            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT COUNT(*) FROM content_reviews WHERE entity_type = 'LESSON' AND entity_id = ?")) {
                ps.setObject(1, lessonEntityId);
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    assertThat(rs.getInt(1)).isEqualTo(4);
                }
            }

            // Invalid entity_type -> 23514 (ck_review_entity_type)
            assertThatThrownBy(() -> insertReview(conn, "VIDEO", lessonEntityId, "SUBMIT", moderator, null))
                    .isInstanceOf(SQLException.class)
                    .extracting(ex -> ((SQLException) ex).getSQLState())
                    .isEqualTo("23514");

            // Invalid action -> 23514 (ck_review_action)
            assertThatThrownBy(() -> insertReview(conn, "LESSON", lessonEntityId, "HACK", moderator, null))
                    .isInstanceOf(SQLException.class)
                    .extracting(ex -> ((SQLException) ex).getSQLState())
                    .isEqualTo("23514");
        }
    }

    @Test
    @Order(3)
    @DisplayName("notifications: should support JSONB payload, unread bell counter partial index, read_at lifecycle, and cascade on user delete")
    void v005_notifications_shouldManageUnreadLifecycleAndCascadeOnUserDelete() throws SQLException {
        try (Connection conn = openConnection()) {
            UUID student = createUser(conn, "+201710000001", "طالب الإشعارات", "STUDENT");

            long n1 = insertNotification(conn, student, "EXAM_PUBLISHED", "امتحان جديد متاح", "{\"examId\":\"111\"}");
            long n2 = insertNotification(conn, student, "GRADE_RELEASED", "ظهرت نتيجة الامتحان", "{\"attemptId\":\"222\"}");
            insertNotification(conn, student, "LESSON_PUBLISHED", "درس جديد في الفيزياء", "{\"lessonId\":\"333\"}");

            assertThat(countUnreadNotifications(conn, student)).isEqualTo(3);

            // Mark two notifications as read
            try (PreparedStatement ps = conn.prepareStatement(
                    "UPDATE notifications SET read_at = now() WHERE id IN (?, ?) AND user_id = ?")) {
                ps.setLong(1, n1);
                ps.setLong(2, n2);
                ps.setObject(3, student);
                assertThat(ps.executeUpdate()).isEqualTo(2);
            }

            assertThat(countUnreadNotifications(conn, student)).isEqualTo(1);

            // D-012: Deleting student user cascades and deletes their notifications
            try (PreparedStatement ps = conn.prepareStatement("DELETE FROM users WHERE id = ?")) {
                ps.setObject(1, student);
                assertThat(ps.executeUpdate()).isEqualTo(1);
            }
            assertThat(countUnreadNotifications(conn, student)).isZero();
        }
    }

    @Test
    @Order(4)
    @DisplayName("audit_log: should record sensitive events (BR-12 grade override, device reset) and strictly forbid UPDATE or DELETE by trigger and app user role")
    void v005_auditLog_shouldBeStrictlyAppendOnlyForAppUserAndSuperuser() throws SQLException {
        try (Connection conn = openConnection()) {
            UUID teacher = createUser(conn, "+201720000001", "أ/ محمود المصحح", "TEACHER");
            String attemptId = UUID.randomUUID().toString();

            // Record BR-12 grade modification audit event with INET and JSONB meta
            long auditId;
            try (PreparedStatement ps = conn.prepareStatement("""
                    INSERT INTO audit_log (actor_id, actor_role, action, entity_type, entity_id, ip, meta)
                    VALUES (?, 'TEACHER', 'GRADE_OVERRIDDEN', 'EXAM_ATTEMPT', ?, '197.55.10.20'::inet,
                            '{"before": 12.5, "after": 15.0, "reason": "مراجعة إجابة السؤال المقالي"}'::jsonb)
                    RETURNING id
                    """)) {
                ps.setObject(1, teacher);
                ps.setString(2, attemptId);
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    auditId = rs.getLong(1);
                }
            }

            // Query audit event by entity (ix_audit_entity) and actor (ix_audit_actor)
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT action, host(ip), meta->>'reason' FROM audit_log WHERE entity_type = 'EXAM_ATTEMPT' AND entity_id = ?")) {
                ps.setString(1, attemptId);
                try (ResultSet rs = ps.executeQuery()) {
                    assertThat(rs.next()).isTrue();
                    assertThat(rs.getString(1)).isEqualTo("GRADE_OVERRIDDEN");
                    assertThat(rs.getString(2)).isEqualTo("197.55.10.20");
                    assertThat(rs.getString(3)).contains("مراجعة إجابة");
                }
            }

            // 1. Trigger Defense-in-Depth: Direct UPDATE or DELETE on audit_log MUST fail with SQLSTATE 42501
            assertThatThrownBy(() -> {
                try (PreparedStatement ps = conn.prepareStatement(
                        "UPDATE audit_log SET action = 'TAMPERED' WHERE id = ?")) {
                    ps.setLong(1, auditId);
                    ps.executeUpdate();
                }
            }).isInstanceOf(SQLException.class)
              .extracting(ex -> ((SQLException) ex).getSQLState())
              .isEqualTo("42501");

            assertThatThrownBy(() -> {
                try (PreparedStatement ps = conn.prepareStatement(
                        "DELETE FROM audit_log WHERE id = ?")) {
                    ps.setLong(1, auditId);
                    ps.executeUpdate();
                }
            }).isInstanceOf(SQLException.class)
              .extracting(ex -> ((SQLException) ex).getSQLState())
              .isEqualTo("42501");

            // 2. Least-Privilege Application User Role test:
            // Create a restricted app role with only SELECT & INSERT on audit_log
            try (Statement stmt = conn.createStatement()) {
                stmt.execute("""
                        DO $$
                        BEGIN
                            IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'taleb_app_role') THEN
                                CREATE ROLE taleb_app_role NOLOGIN;
                            END IF;
                        END
                        $$;
                        """);
                stmt.execute("GRANT USAGE ON SCHEMA public TO taleb_app_role");
                stmt.execute("REVOKE ALL ON TABLE audit_log FROM taleb_app_role");
                stmt.execute("GRANT SELECT, INSERT ON TABLE audit_log TO taleb_app_role");
            }

            try (Statement stmt = conn.createStatement()) {
                stmt.execute("SET ROLE taleb_app_role");

                // App user CAN insert a new audit log entry
                stmt.execute("""
                        INSERT INTO audit_log (action, entity_type, entity_id, meta)
                        VALUES ('DEVICE_RESET', 'USER', 'u-123', '{"by":"SUPPORT"}'::jsonb)
                        """);

                // App user CANNOT update audit_log -> 42501 (insufficient_privilege)
                assertThatThrownBy(() ->
                        stmt.execute("UPDATE audit_log SET action = 'HACKED' WHERE id = " + auditId)
                ).isInstanceOf(SQLException.class)
                 .extracting(ex -> ((SQLException) ex).getSQLState())
                 .isEqualTo("42501");

                // App user CANNOT delete from audit_log -> 42501 (insufficient_privilege)
                assertThatThrownBy(() ->
                        stmt.execute("DELETE FROM audit_log WHERE id = " + auditId)
                ).isInstanceOf(SQLException.class)
                 .extracting(ex -> ((SQLException) ex).getSQLState())
                 .isEqualTo("42501");
            } finally {
                try (Statement resetStmt = conn.createStatement()) {
                    resetStmt.execute("RESET ROLE");
                }
            }

            // Confirm the audit row is still completely intact
            try (PreparedStatement ps = conn.prepareStatement("SELECT action FROM audit_log WHERE id = ?")) {
                ps.setLong(1, auditId);
                try (ResultSet rs = ps.executeQuery()) {
                    assertThat(rs.next()).isTrue();
                    assertThat(rs.getString(1)).isEqualTo("GRADE_OVERRIDDEN");
                }
            }
        }
    }

    @Test
    @Order(5)
    @DisplayName("shedlock: should enforce primary key uniqueness on job name for distributed scheduler locking")
    void v005_shedlock_shouldEnforceUniqueJobLock() throws SQLException {
        try (Connection conn = openConnection()) {
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO shedlock (name, lock_until, locked_at, locked_by) " +
                            "VALUES ('autoSubmitExpiredExams', now() + interval '1 minute', now(), 'node-1')")) {
                assertThat(ps.executeUpdate()).isEqualTo(1);
            }

            // Duplicate lock insertion for the same job name MUST fail with 23505
            assertThatThrownBy(() -> {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO shedlock (name, lock_until, locked_at, locked_by) " +
                                "VALUES ('autoSubmitExpiredExams', now() + interval '1 minute', now(), 'node-2')")) {
                    ps.executeUpdate();
                }
            }).isInstanceOf(SQLException.class)
              .extracting(ex -> ((SQLException) ex).getSQLState())
              .isEqualTo("23505");
        }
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

    private static void insertReview(Connection conn, String entityType, UUID entityId, String action, UUID actorId, String note) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO content_reviews (entity_type, entity_id, action, actor_id, note) VALUES (?, ?, ?, ?, ?)")) {
            ps.setString(1, entityType);
            ps.setObject(2, entityId);
            ps.setString(3, action);
            ps.setObject(4, actorId);
            ps.setString(5, note);
            ps.executeUpdate();
        }
    }

    private static long insertNotification(Connection conn, UUID userId, String type, String title, String payloadJson) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO notifications (user_id, type, title, payload) VALUES (?, ?, ?, ?::jsonb) RETURNING id")) {
            ps.setObject(1, userId);
            ps.setString(2, type);
            ps.setString(3, title);
            ps.setString(4, payloadJson);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private static int countUnreadNotifications(Connection conn, UUID userId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT COUNT(*) FROM notifications WHERE user_id = ? AND read_at IS NULL")) {
            ps.setObject(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }
}
