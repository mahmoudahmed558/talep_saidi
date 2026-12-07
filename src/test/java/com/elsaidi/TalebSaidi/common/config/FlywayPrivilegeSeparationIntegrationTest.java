package com.elsaidi.TalebSaidi.common.config;

import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Real PostgreSQL 18 integration proof of Flyway privilege separation (PROD-CFG-05):
 * <ul>
 *   <li>Dedicated {@code lms_owner} role executes migrations on empty DB and idempotently on already-migrated DB.</li>
 *   <li>Runtime {@code lms_app} role operates strictly in {@code validate-only} mode (zero DDL).</li>
 *   <li>Runtime refuses startup on empty DB, pending migration, or failed migration state.</li>
 *   <li>PostgreSQL enforces least privilege on {@code lms_app}: zero ownership, zero DDL, read-only
 *       {@code flyway_schema_history}, and append-only {@code audit_log}.</li>
 * </ul>
 */
class FlywayPrivilegeSeparationIntegrationTest {

    private static final String OWNER_PASS = "OwnerPass_TestOnly_98765!";
    private static final String APP_PASS = "AppPass_TestOnly_12345!";

    static boolean isPostgres18Available() {
        return Postgres18TestServer.isAvailable();
    }

    @Test
    @EnabledIf("isPostgres18Available")
    @DisplayName("PROD-CFG-05: Full lms_owner migration + lms_app validate-only lifecycle & least-privilege enforcement on PostgreSQL 18")
    void flywayPrivilegeSeparation_fullLifecycleAndNegativeGates() throws Exception {
        String rolesSql = Files.readString(Path.of("ops/sql/init-least-privilege-roles.sql"))
                .replace("REPLACE_AT_PROVISIONING_TIME", APP_PASS);

        try (Postgres18TestServer pg = Postgres18TestServer.start()) {
            // 1. Provision isolated lms_owner & database on clean PG 18
            try (Connection superConn = DriverManager.getConnection(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword());
                 Statement st = superConn.createStatement()) {
                st.execute("CREATE ROLE lms_owner LOGIN PASSWORD '" + OWNER_PASS + "'");
                st.execute("CREATE DATABASE lms_priv_test OWNER lms_owner");
                st.execute("GRANT ALL PRIVILEGES ON DATABASE lms_priv_test TO lms_owner");
            }

            String dbUrl = pg.getJdbcUrl().replaceAll("/[^/?]+$", "/lms_priv_test");

            // Grant public schema ownership to lms_owner (matches official POSTGRES_USER=lms_owner bootstrap)
            try (Connection superDbConn = DriverManager.getConnection(dbUrl, pg.getUsername(), pg.getPassword());
                 Statement st = superDbConn.createStatement()) {
                st.execute("ALTER SCHEMA public OWNER TO lms_owner");
            }

            // Provision lms_app role & apply least-privilege SQL BEFORE migration (verifies idempotency of init-least-privilege-roles.sql)
            try (Connection superDbConn = DriverManager.getConnection(dbUrl, pg.getUsername(), pg.getPassword());
                 Statement st = superDbConn.createStatement()) {
                st.execute(rolesSql);
            }

            // 2. Negative gate: lms_app in validate-only mode MUST FAIL on unmigrated empty DB (zero DDL attempted)
            Flyway appFlyway = buildFlyway(dbUrl, "lms_app", APP_PASS, "classpath:db/migration");
            assertThatThrownBy(() -> FlywayExecutionModeConfig.executeStrategy(appFlyway, "validate-only"))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("zero applied Flyway migrations");

            // 3. Positive: lms_owner runs full migration on empty PostgreSQL 18 DB
            Flyway ownerFlyway = buildFlyway(dbUrl, "lms_owner", OWNER_PASS, "classpath:db/migration");
            assertThatCode(() -> FlywayExecutionModeConfig.executeStrategy(ownerFlyway, "migrate"))
                    .doesNotThrowAnyException();
            assertThat(ownerFlyway.info().applied().length).isGreaterThanOrEqualTo(6);
            assertThat(ownerFlyway.info().pending()).isEmpty();

            // Re-apply least-privilege SQL after first migration to lock audit_log & flyway_schema_history
            try (Connection superDbConn = DriverManager.getConnection(dbUrl, pg.getUsername(), pg.getPassword());
                 Statement st = superDbConn.createStatement()) {
                st.execute(rolesSql);
            }

            // 4. Positive: lms_owner migration is idempotent on already-migrated DB
            assertThatCode(() -> FlywayExecutionModeConfig.executeStrategy(ownerFlyway, "migrate"))
                    .doesNotThrowAnyException();

            // 5. Positive: lms_app passes validate-only cleanly with zero DDL
            assertThatCode(() -> FlywayExecutionModeConfig.executeStrategy(appFlyway, "validate-only"))
                    .doesNotThrowAnyException();

            // 6. Verify strict least-privilege enforcement on lms_app inside PostgreSQL 18
            try (Connection appConn = DriverManager.getConnection(dbUrl, "lms_app", APP_PASS)) {
                // lms_app must own 0 tables in public
                try (PreparedStatement ps = appConn.prepareStatement(
                        "SELECT COUNT(*) FROM pg_tables WHERE schemaname='public' AND tableowner='lms_app'");
                     ResultSet rs = ps.executeQuery()) {
                    assertThat(rs.next()).isTrue();
                    assertThat(rs.getInt(1)).isZero();
                }

                // DDL forbidden: CREATE TABLE, ALTER TABLE, DROP TABLE, TRUNCATE
                assertSqlDenied(appConn, "CREATE TABLE lms_app_forbidden (id int)");
                assertSqlDenied(appConn, "ALTER TABLE users ADD COLUMN hack_col text");
                assertSqlDenied(appConn, "DROP TABLE users");
                assertSqlDenied(appConn, "TRUNCATE TABLE users");

                // flyway_schema_history is SELECT-only for lms_app
                try (Statement st = appConn.createStatement();
                     ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM flyway_schema_history")) {
                    assertThat(rs.next()).isTrue();
                    assertThat(rs.getInt(1)).isGreaterThanOrEqualTo(6);
                }
                assertSqlDenied(appConn, "DELETE FROM flyway_schema_history");
                assertSqlDenied(appConn, "UPDATE flyway_schema_history SET success = false");

                // audit_log is strictly append-only (UPDATE/DELETE forbidden)
                assertSqlDenied(appConn, "UPDATE audit_log SET action = 'TAMPERED'");
                assertSqlDenied(appConn, "DELETE FROM audit_log");
            }

            // 7. Negative gate: pending migration blocks lms_app startup
            Path extraMigrationDir = Files.createTempDirectory("flyway-pending-test-");
            try {
                // Copy nothing else, point Flyway at classpath + temp dir containing an unapplied V999 migration
                Files.writeString(extraMigrationDir.resolve("V999__unapplied_test_gate.sql"), "SELECT 1;");
                Flyway pendingFlyway = Flyway.configure()
                        .dataSource(dbUrl, "lms_app", APP_PASS)
                        .locations("classpath:db/migration", "filesystem:" + extraMigrationDir.toAbsolutePath())
                        .baselineOnMigrate(true)
                        .baselineVersion("0")
                        .validateOnMigrate(true)
                        .cleanDisabled(true)
                        .outOfOrder(false)
                        .load();

                assertThatThrownBy(() -> FlywayExecutionModeConfig.executeStrategy(pendingFlyway, "validate-only"))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("pending Flyway migration");
            } finally {
                Files.deleteIfExists(extraMigrationDir.resolve("V999__unapplied_test_gate.sql"));
                Files.deleteIfExists(extraMigrationDir);
            }

            // 8. Negative gate: failed migration record (success = false) blocks lms_app startup
            try (Connection ownerConn = DriverManager.getConnection(dbUrl, "lms_owner", OWNER_PASS);
                 Statement st = ownerConn.createStatement()) {
                st.execute("INSERT INTO flyway_schema_history "
                        + "(installed_rank, version, description, type, script, checksum, installed_by, execution_time, success) "
                        + "VALUES (999, '998', 'simulated_failed_migration', 'SQL', 'V998__failed.sql', 12345, 'lms_owner', 1, false)");
            }
            assertThatThrownBy(() -> FlywayExecutionModeConfig.executeStrategy(appFlyway, "validate-only"))
                    .hasMessageContaining("failed");
        }
    }

    private static Flyway buildFlyway(String jdbcUrl, String user, String password, String location) {
        return Flyway.configure()
                .dataSource(jdbcUrl, user, password)
                .locations(location)
                .baselineOnMigrate(true)
                .baselineVersion("0")
                .validateOnMigrate(true)
                .cleanDisabled(true)
                .outOfOrder(false)
                .load();
    }

    private static void assertSqlDenied(Connection conn, String sql) {
        assertThatThrownBy(() -> {
            try (Statement st = conn.createStatement()) {
                st.execute(sql);
            }
        }).as("Expected PostgreSQL to deny '%s' for least-privilege role lms_app", sql)
                .isInstanceOf(SQLException.class);
    }
}
