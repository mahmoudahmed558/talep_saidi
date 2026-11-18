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
class V001IdentityMigrationTest {

    private static Postgres18TestServer postgres;

    @BeforeAll
    static void setUpDatabase() {
        postgres = Postgres18TestServer.start();
        Flyway flyway = Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .target("001")
                .validateOnMigrate(true)
                .cleanDisabled(true)
                .outOfOrder(false)
                .load();

        MigrateResult result = flyway.migrate();
        assertThat(result.success).isTrue();
        assertThat(result.targetSchemaVersion).isEqualTo("001");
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
    @DisplayName("V001 should create all 8 identity/teacherspace tables and all required indexes on PostgreSQL 18")
    void v001_shouldCreateAllTablesAndIndexes() throws SQLException {
        List<String> expectedTables = List.of(
                "users", "student_profiles", "teacher_profiles", "teacher_staff",
                "staff_permissions", "devices", "refresh_tokens", "otp_challenges"
        );
        List<String> expectedIndexes = List.of(
                "ux_users_phone", "ux_users_email", "ix_users_role_status",
                "ux_teacher_slug", "ux_teacher_staff_user", "ix_staff_teacher",
                "ux_devices_user_fingerprint", "ux_refresh_token_hash",
                "ix_refresh_user", "ix_refresh_family", "ix_refresh_expiry",
                "ix_otp_phone_created"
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
    @DisplayName("V001 minimal seed should insert users, student/teacher profiles, staff, permissions, devices, tokens, and OTP with native UUIDv7")
    void v001_minimalSeed_shouldInsertFullGraphWithUuidV7Defaults() throws SQLException {
        try (Connection conn = openConnection()) {
            UUID teacherAId = insertUser(conn, "+201000000001", "teacher.a@elsaidi.edu.eg", "أ/ محمود الصعيدي", "TEACHER", "ACTIVE");
            UUID teacherBId = insertUser(conn, "+201000000002", "teacher.b@elsaidi.edu.eg", "أ/ أحمد المنياوي", "TEACHER", "ACTIVE");
            UUID moderatorId = insertUser(conn, "+201000000003", "mod1@elsaidi.edu.eg", "مساعد الفيزياء", "MODERATOR", "ACTIVE");
            UUID studentId = insertUser(conn, "+201000000004", "student1@elsaidi.edu.eg", "طالب ثالثة ثانوي", "STUDENT", "ACTIVE");

            // Verify PostgreSQL 18 DEFAULT uuidv7() produces RFC 9562 version 7 UUIDs
            assertThat(teacherAId.version()).isEqualTo(7);
            assertThat(studentId.version()).isEqualTo(7);

            // Student profile
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO student_profiles (user_id, grade_level, governorate, parent_phone) VALUES (?, 'SEC_3', 'Assiut', '+201099999999')")) {
                ps.setObject(1, studentId);
                assertThat(ps.executeUpdate()).isEqualTo(1);
            }

            // Teacher A & B profiles
            insertTeacherProfile(conn, teacherAId, "أ/ محمود الصعيدي", "mahmoud-physics", "Physics");
            insertTeacherProfile(conn, teacherBId, "أ/ أحمد المنياوي", "ahmed-math", "Mathematics");

            // Link Moderator to Teacher A
            UUID staffId;
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO teacher_staff (teacher_id, staff_user_id) VALUES (?, ?) RETURNING id")) {
                ps.setObject(1, teacherAId);
                ps.setObject(2, moderatorId);
                try (ResultSet rs = ps.executeQuery()) {
                    assertThat(rs.next()).isTrue();
                    staffId = rs.getObject(1, UUID.class);
                    assertThat(staffId.version()).isEqualTo(7);
                }
            }

            // Grant granular permissions to Moderator
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO staff_permissions (staff_id, permission) VALUES (?, ?), (?, ?)")) {
                ps.setObject(1, staffId);
                ps.setString(2, "CONTENT_DRAFT");
                ps.setObject(3, staffId);
                ps.setString(4, "ESSAY_GRADE");
                assertThat(ps.executeUpdate()).isEqualTo(2);
            }

            // Register device & refresh token for student
            UUID deviceId;
            String fingerprint = "a".repeat(64);
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO devices (user_id, fingerprint_hash, label) VALUES (?, ?, 'Chrome on Android') RETURNING id")) {
                ps.setObject(1, studentId);
                ps.setString(2, fingerprint);
                try (ResultSet rs = ps.executeQuery()) {
                    assertThat(rs.next()).isTrue();
                    deviceId = rs.getObject(1, UUID.class);
                }
            }

            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO refresh_tokens (user_id, family_id, device_id, token_hash, expires_at) " +
                            "VALUES (?, uuidv7(), ?, ?, now() + interval '7 days')")) {
                ps.setObject(1, studentId);
                ps.setObject(2, deviceId);
                ps.setString(3, "b".repeat(64));
                assertThat(ps.executeUpdate()).isEqualTo(1);
            }

            // OTP challenge
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO otp_challenges (phone, purpose, code_hash, expires_at) " +
                            "VALUES ('+201000000004', 'REGISTER', ?, now() + interval '5 minutes')")) {
                ps.setString(1, "c".repeat(64));
                assertThat(ps.executeUpdate()).isEqualTo(1);
            }
        }
    }

    @Test
    @Order(3)
    @DisplayName("BR-03 & Unique Constraints: should enforce single-teacher per moderator, unique phone, case-insensitive email, and unique slug")
    void v001_uniqueConstraints_shouldEnforceBr03AndPreventDuplicates() throws SQLException {
        try (Connection conn = openConnection()) {
            UUID teacher1 = insertUser(conn, "+201110000001", "t1@elsaidi.edu.eg", "Teacher 1", "TEACHER", "ACTIVE");
            UUID teacher2 = insertUser(conn, "+201110000002", "t2@elsaidi.edu.eg", "Teacher 2", "TEACHER", "ACTIVE");
            UUID mod = insertUser(conn, "+201110000003", "mod.unique@elsaidi.edu.eg", "Moderator", "MODERATOR", "ACTIVE");

            insertTeacherProfile(conn, teacher1, "Teacher 1", "teacher-one-slug", "Chemistry");
            insertTeacherProfile(conn, teacher2, "Teacher 2", "teacher-two-slug", "Biology");

            // Link moderator to Teacher 1 -> succeeds
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO teacher_staff (teacher_id, staff_user_id) VALUES (?, ?)")) {
                ps.setObject(1, teacher1);
                ps.setObject(2, mod);
                assertThat(ps.executeUpdate()).isEqualTo(1);
            }

            // BR-03: Attempting to link the SAME moderator to Teacher 2 MUST fail with 23505 (unique_violation)
            assertThatThrownBy(() -> {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO teacher_staff (teacher_id, staff_user_id) VALUES (?, ?)")) {
                    ps.setObject(1, teacher2);
                    ps.setObject(2, mod);
                    ps.executeUpdate();
                }
            }).isInstanceOf(SQLException.class)
              .extracting(ex -> ((SQLException) ex).getSQLState())
              .isEqualTo("23505");

            // Duplicate phone MUST fail with 23505
            assertThatThrownBy(() ->
                    insertUser(conn, "+201110000001", "other@elsaidi.edu.eg", "Dup Phone", "STUDENT", "PENDING")
            ).isInstanceOf(SQLException.class)
             .extracting(ex -> ((SQLException) ex).getSQLState())
             .isEqualTo("23505");

            // Case-insensitive duplicate email (MOD.UNIQUE@ELSAIDI.EDU.EG) MUST fail with 23505
            assertThatThrownBy(() ->
                    insertUser(conn, "+201110000099", "MOD.UNIQUE@ELSAIDI.EDU.EG", "Dup Email", "STUDENT", "PENDING")
            ).isInstanceOf(SQLException.class)
             .extracting(ex -> ((SQLException) ex).getSQLState())
             .isEqualTo("23505");

            // Multiple NULL emails MUST succeed (partial unique index WHERE email IS NOT NULL)
            UUID noEmail1 = insertUser(conn, "+201110000010", null, "No Email 1", "STUDENT", "PENDING");
            UUID noEmail2 = insertUser(conn, "+201110000011", null, "No Email 2", "STUDENT", "PENDING");
            assertThat(noEmail1).isNotEqualTo(noEmail2);

            // Duplicate teacher slug MUST fail with 23505
            assertThatThrownBy(() ->
                    insertTeacherProfile(conn, noEmail1, "Another Teacher", "teacher-one-slug", "Arabic")
            ).isInstanceOf(SQLException.class)
             .extracting(ex -> ((SQLException) ex).getSQLState())
             .isEqualTo("23505");
        }
    }

    @Test
    @Order(4)
    @DisplayName("CHECK Constraints: should reject invalid role, status, grade_level, teacher quotas, and OTP purpose")
    void v001_checkConstraints_shouldRejectInvalidDomainValues() throws SQLException {
        try (Connection conn = openConnection()) {
            // Invalid role -> 23514 (check_violation)
            assertThatThrownBy(() ->
                    insertUser(conn, "+201220000001", null, "Bad Role", "HACKER", "ACTIVE")
            ).isInstanceOf(SQLException.class)
             .extracting(ex -> ((SQLException) ex).getSQLState())
             .isEqualTo("23514");

            // Invalid user status -> 23514
            assertThatThrownBy(() ->
                    insertUser(conn, "+201220000002", null, "Bad Status", "STUDENT", "BANNED_FOREVER")
            ).isInstanceOf(SQLException.class)
             .extracting(ex -> ((SQLException) ex).getSQLState())
             .isEqualTo("23514");

            UUID validUser = insertUser(conn, "+201220000003", null, "Valid User", "STUDENT", "ACTIVE");

            // Invalid grade_level (only SEC_1, SEC_2, SEC_3 allowed per D-007) -> 23514
            assertThatThrownBy(() -> {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO student_profiles (user_id, grade_level, governorate) VALUES (?, 'PREP_3', 'Sohag')")) {
                    ps.setObject(1, validUser);
                    ps.executeUpdate();
                }
            }).isInstanceOf(SQLException.class)
              .extracting(ex -> ((SQLException) ex).getSQLState())
              .isEqualTo("23514");

            // Invalid max_students <= 0 -> 23514
            assertThatThrownBy(() -> {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO teacher_profiles (user_id, display_name, slug, subject, max_students) VALUES (?, 'T', 'bad-quota', 'Math', 0)")) {
                    ps.setObject(1, validUser);
                    ps.executeUpdate();
                }
            }).isInstanceOf(SQLException.class)
              .extracting(ex -> ((SQLException) ex).getSQLState())
              .isEqualTo("23514");

            // Invalid OTP purpose -> 23514
            assertThatThrownBy(() -> {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO otp_challenges (phone, purpose, code_hash, expires_at) VALUES ('+201220000003', 'DELETE_DB', ?, now() + interval '5 minutes')")) {
                    ps.setString(1, "d".repeat(64));
                    ps.executeUpdate();
                }
            }).isInstanceOf(SQLException.class)
              .extracting(ex -> ((SQLException) ex).getSQLState())
              .isEqualTo("23514");
        }
    }

    @Test
    @Order(5)
    @DisplayName("Foreign Keys & Cascade: should cascade staff_permissions and student PII on delete, while protecting teacher_profiles from accidental deletion")
    void v001_foreignKeyAndCascade_shouldEnforceCascadeAndRestrictPolicies() throws SQLException {
        try (Connection conn = openConnection()) {
            UUID teacherId = insertUser(conn, "+201330000001", null, "Protected Teacher", "TEACHER", "ACTIVE");
            UUID staffUserId = insertUser(conn, "+201330000002", null, "Temp Staff", "MODERATOR", "ACTIVE");
            UUID deletableStudentId = insertUser(conn, "+201330000003", null, "Deletable Student", "STUDENT", "ACTIVE");

            insertTeacherProfile(conn, teacherId, "Protected Teacher", "protected-teacher", "History");

            // 1. Teacher profile is protected by RESTRICT FK -> deleting teacher user MUST fail with 23503 (foreign_key_violation)
            assertThatThrownBy(() -> {
                try (PreparedStatement ps = conn.prepareStatement("DELETE FROM users WHERE id = ?")) {
                    ps.setObject(1, teacherId);
                    ps.executeUpdate();
                }
            }).isInstanceOf(SQLException.class)
              .extracting(ex -> ((SQLException) ex).getSQLState())
              .isEqualTo("23503");

            // 2. Deleting teacher_staff cascades to staff_permissions
            UUID staffId;
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO teacher_staff (teacher_id, staff_user_id) VALUES (?, ?) RETURNING id")) {
                ps.setObject(1, teacherId);
                ps.setObject(2, staffUserId);
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    staffId = rs.getObject(1, UUID.class);
                }
            }
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO staff_permissions (staff_id, permission) VALUES (?, 'QUESTION_EDIT')")) {
                ps.setObject(1, staffId);
                ps.executeUpdate();
            }
            try (PreparedStatement ps = conn.prepareStatement("DELETE FROM teacher_staff WHERE id = ?")) {
                ps.setObject(1, staffId);
                assertThat(ps.executeUpdate()).isEqualTo(1);
            }
            try (PreparedStatement ps = conn.prepareStatement("SELECT COUNT(*) FROM staff_permissions WHERE staff_id = ?")) {
                ps.setObject(1, staffId);
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    assertThat(rs.getInt(1)).isZero();
                }
            }

            // 3. D-012: Deleting student user cascades to student_profiles, devices, and refresh_tokens
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO student_profiles (user_id, grade_level, governorate) VALUES (?, 'SEC_2', 'Qena')")) {
                ps.setObject(1, deletableStudentId);
                ps.executeUpdate();
            }
            UUID deviceId;
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO devices (user_id, fingerprint_hash) VALUES (?, ?) RETURNING id")) {
                ps.setObject(1, deletableStudentId);
                ps.setString(2, "e".repeat(64));
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    deviceId = rs.getObject(1, UUID.class);
                }
            }
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO refresh_tokens (user_id, family_id, device_id, token_hash, expires_at) VALUES (?, uuidv7(), ?, ?, now() + interval '1 day')")) {
                ps.setObject(1, deletableStudentId);
                ps.setObject(2, deviceId);
                ps.setString(3, "f".repeat(64));
                ps.executeUpdate();
            }

            try (PreparedStatement ps = conn.prepareStatement("DELETE FROM users WHERE id = ?")) {
                ps.setObject(1, deletableStudentId);
                assertThat(ps.executeUpdate()).isEqualTo(1);
            }

            assertThat(countByUserId(conn, "student_profiles", deletableStudentId)).isZero();
            assertThat(countByUserId(conn, "devices", deletableStudentId)).isZero();
            assertThat(countByUserId(conn, "refresh_tokens", deletableStudentId)).isZero();
        }
    }

    private static UUID insertUser(Connection conn, String phone, String email, String fullName, String role, String status) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO users (phone, email, password_hash, full_name, role, status) VALUES (?, ?, '$2a$10$dummybcrypt', ?, ?, ?) RETURNING id")) {
            ps.setString(1, phone);
            ps.setString(2, email);
            ps.setString(3, fullName);
            ps.setString(4, role);
            ps.setString(5, status);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getObject(1, UUID.class);
            }
        }
    }

    private static void insertTeacherProfile(Connection conn, UUID userId, String displayName, String slug, String subject) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO teacher_profiles (user_id, display_name, slug, subject) VALUES (?, ?, ?, ?)")) {
            ps.setObject(1, userId);
            ps.setString(2, displayName);
            ps.setString(3, slug);
            ps.setString(4, subject);
            ps.executeUpdate();
        }
    }

    private static int countByUserId(Connection conn, String table, UUID userId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT COUNT(*) FROM " + table + " WHERE user_id = ?")) {
            ps.setObject(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }
}
