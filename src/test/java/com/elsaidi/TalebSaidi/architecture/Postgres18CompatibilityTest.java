package com.elsaidi.TalebSaidi.architecture;

import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;

import java.sql.Array;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIf("isPostgres18Available")
class Postgres18CompatibilityTest {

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
    @DisplayName("DB-011: Server version must be PostgreSQL 18.0 or higher")
    void testServerVersionIs18OrHigher() throws Exception {
        try (Connection conn = newConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("SHOW server_version_num")) {
            assertThat(rs.next()).isTrue();
            int versionNum = rs.getInt(1);
            assertThat(versionNum).isGreaterThanOrEqualTo(180000);
        }
    }

    @Test
    @DisplayName("DB-011: Native uuidv7() function must generate valid RFC 9562 Version 7 UUIDs")
    void testNativeUuidv7GeneratesValidVersion7() throws Exception {
        try (Connection conn = newConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT uuidv7()")) {
            assertThat(rs.next()).isTrue();
            UUID id = rs.getObject(1, UUID.class);
            assertThat(id).isNotNull();
            assertThat(id.version()).isEqualTo(7);
            assertThat(id.variant()).isEqualTo(2); // RFC 4122 / RFC 9562 variant
        }
    }

    @Test
    @DisplayName("DB-011: Table exam_attempts reloptions must have fillfactor=80 and autovacuum_vacuum_scale_factor=0.02")
    void testExamAttemptsReloptions() throws Exception {
        try (Connection conn = newConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT reloptions FROM pg_class WHERE relname = 'exam_attempts'")) {
            try (ResultSet rs = ps.executeQuery()) {
                assertThat(rs.next()).isTrue();
                Array optionsArray = rs.getArray("reloptions");
                assertThat(optionsArray).isNotNull();
                String[] options = (String[]) optionsArray.getArray();
                List<String> optionsList = Arrays.asList(options);
                assertThat(optionsList).contains("fillfactor=80");
                assertThat(optionsList).contains("autovacuum_vacuum_scale_factor=0.02");
            }
        }
    }

    @Test
    @DisplayName("DB-011: All 32 business tables (V001..V016) must exist in the public schema")
    void testAllThirtyTablesExistInPublicSchema() throws Exception {
        Set<String> expectedTables = Set.of(
                // 1. Identity & Teacherspace (8)
                "users", "student_profiles", "teacher_profiles", "teacher_staff",
                "staff_permissions", "devices", "refresh_tokens", "otp_challenges",
                // 2. Catalog & Media (7)
                "courses", "course_sections", "video_assets", "lessons",
                "lesson_attachments", "learning_paths", "learning_path_courses",
                // 3. Enrollment & Learning (4)
                "enrollments", "activation_code_batches", "activation_codes", "lesson_progress",
                // 4. Assessment & Grading (9)
                "questions", "question_options", "question_groups", "question_batch_imports",
                "exams", "exam_questions",
                "exam_question_options", "exam_attempts", "attempt_answers",
                // 5. Platform, Settings & Governance (8)
                "content_reviews", "notifications", "audit_log", "shedlock",
                "platform_settings", "platform_lookups",
                "admin_broadcasts", "admin_broadcast_deliveries"
        );

        List<String> actualTables = new ArrayList<>();
        try (Connection conn = newConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(
                     "SELECT table_name FROM information_schema.tables " +
                             "WHERE table_schema = 'public' AND table_type = 'BASE TABLE'")) {
            while (rs.next()) {
                actualTables.add(rs.getString("table_name"));
            }
        }

        assertThat(actualTables).containsAll(expectedTables);
    }

    @Test
    @DisplayName("DB-011: All 17 Flyway migrations (V001..V017) must be applied successfully in order")
    void testFlywayMigrationsAppliedCleanly() throws Exception {
        List<String> versions = new ArrayList<>();
        try (Connection conn = newConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(
                     "SELECT version, success FROM flyway_schema_history ORDER BY installed_rank")) {
            while (rs.next()) {
                assertThat(rs.getBoolean("success")).isTrue();
                versions.add(rs.getString("version"));
            }
        }

        assertThat(versions).containsExactly(
                "001", "002", "003", "004", "005", "006", "007", "008", "009", "010",
                "011", "012", "013", "014", "015", "016", "017", "018", "019", "020", "021"
        );
    }

    @Test
    @DisplayName("DB-011: Session timeout configuration should be supported and readable")
    void testSessionTimeoutConfiguration() throws Exception {
        try (Connection conn = newConnection();
             Statement stmt = conn.createStatement()) {
            stmt.execute("SET statement_timeout = '15s'");
            try (ResultSet rs = stmt.executeQuery("SHOW statement_timeout")) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getString(1)).isEqualTo("15s");
            }
        }
    }
}
