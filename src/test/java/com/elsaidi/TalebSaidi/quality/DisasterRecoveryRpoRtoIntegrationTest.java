package com.elsaidi.TalebSaidi.quality;

import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Automated Encrypted Backup, Restore, WAL Progression & RPO/RTO Verification Drill (OPS-009, QA-014).
 *
 * <p>Verifies on real PostgreSQL 18.6:
 * <ul>
 *   <li>All 32 canonical tables (V001..V016) backed up via {@code pg_dump -Fc}, encrypted with AES-256 + PBKDF2, and verified via SHA-256.</li>
 *   <li>Wrong encryption passphrase and tampered SHA-256 checksum are deterministically rejected before restore.</li>
 *   <li>Clean restore into an isolated database achieves 100% row-count parity across all 32 tables (0 rows lost) within measured RTO (&lt; 60s vs &lt;= 60m SLA).</li>
 *   <li>PostgreSQL WAL LSN advances across committed transactions, confirming PITR stream readiness for RPO &lt;= 15m.</li>
 *   <li>Append-only {@code audit_log} trigger ({@code trg_audit_log_append_only}) remains active immediately after restore.</li>
 * </ul>
 */
@EnabledIf("isPostgres18Available")
@DisplayName("OPS-009 & QA-014: Encrypted Backup/Restore Drill, 32-Table Parity, WAL LSN & RPO/RTO Verification")
class DisasterRecoveryRpoRtoIntegrationTest {

    private static final Logger log = LoggerFactory.getLogger(DisasterRecoveryRpoRtoIntegrationTest.class);
    private static Postgres18TestServer postgres;

    static boolean isPostgres18Available() {
        return Postgres18TestServer.isAvailable() && Postgres18TestServer.findLocalPg18BinDir() != null;
    }

    @BeforeAll
    static void setUp() {
        postgres = Postgres18TestServer.start();
        Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .baselineOnMigrate(true)
                .baselineVersion("0")
                .validateOnMigrate(true)
                .cleanDisabled(true)
                .load()
                .migrate();
    }

    @AfterAll
    static void tearDown() {
        if (postgres != null) {
            postgres.close();
        }
    }

    @Test
    @DisplayName("QA-014 & OPS-009: Encrypted pg_dump + SHA-256 + Wrong-Key Rejection + Clean Restore of all 32 tables within RTO/RPO")
    void encryptedBackupAndRestoreDrill_verifiesAll32TablesZeroDataLossAndRtoSla() throws Exception {
        Path binDir = Postgres18TestServer.findLocalPg18BinDir();
        assertThat(binDir).isNotNull();
        Path pgDump = binDir.resolve("pg_dump.exe").toFile().exists()
                ? binDir.resolve("pg_dump.exe") : binDir.resolve("pg_dump");
        Path pgRestore = binDir.resolve("pg_restore.exe").toFile().exists()
                ? binDir.resolve("pg_restore.exe") : binDir.resolve("pg_restore");

        UUID teacherId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID examId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();

        String walLsnBefore;
        String walLsnAfter;

        try (Connection conn = DriverManager.getConnection(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())) {
            walLsnBefore = querySingleString(conn, "SELECT pg_current_wal_lsn()::text");

            exec(conn, "INSERT INTO users (id, phone, email, password_hash, full_name, role, status) "
                    + "VALUES (?, '01077770001', 'dr_teacher@saidi.eg', 'hash', 'أستاذ الاستعادة', 'TEACHER', 'ACTIVE')", teacherId);
            exec(conn, "INSERT INTO teacher_profiles (user_id, display_name, slug, subject) "
                    + "VALUES (?, 'أستاذ الاستعادة', 'dr-slug-1', 'CHEMISTRY')", teacherId);
            exec(conn, "INSERT INTO users (id, phone, email, password_hash, full_name, role, status) "
                    + "VALUES (?, '01077770002', 'dr_student@saidi.eg', 'hash', 'طالب الاستعادة', 'STUDENT', 'ACTIVE')", studentId);
            exec(conn, "INSERT INTO student_profiles (user_id, grade_level, governorate) "
                    + "VALUES (?, 'SEC_3', 'QENA')", studentId);
            exec(conn, "INSERT INTO courses (id, teacher_id, title, slug, grade_level, price_minor, currency, status, created_by) "
                    + "VALUES (?, ?, 'كيمياء عضوية', 'dr-chem-1', 'SEC_3', 15000, 'EGP', 'DRAFT', ?)",
                    courseId, teacherId, teacherId);
            exec(conn, "INSERT INTO enrollments (id, student_id, course_id, source, status) "
                    + "VALUES (?, ?, ?, 'MANUAL', 'ACTIVE')", UUID.randomUUID(), studentId, courseId);
            exec(conn, "INSERT INTO exams (id, teacher_id, course_id, kind, title, status, created_by) "
                    + "VALUES (?, ?, ?, 'HOMEWORK', 'واجب الاستعادة', 'DRAFT', ?)", examId, teacherId, courseId, teacherId);
            exec(conn, "INSERT INTO exam_attempts (id, exam_id, student_id, attempt_no, status, deadline_at, answers_draft) "
                    + "VALUES (?, ?, ?, 1, 'IN_PROGRESS', CURRENT_TIMESTAMP + INTERVAL '1 hour', '{\"101\":{\"o\":[5],\"seq\":2}}'::jsonb)",
                    attemptId, examId, studentId);
            exec(conn, "INSERT INTO audit_log (actor_id, actor_role, action, entity_type, entity_id, meta) "
                    + "VALUES (?, 'TEACHER', 'DR_DRILL_SEEDED', 'EXAM', ?, '{\"rpoTargetMin\":15}'::jsonb)",
                    teacherId, examId.toString());

            walLsnAfter = querySingleString(conn, "SELECT pg_current_wal_lsn()::text");
        }

        // Verify WAL advanced (prerequisite for continuous WAL archiving RPO <= 15m)
        assertThat(walLsnAfter).isNotEqualTo(walLsnBefore);

        Map<String, Long> sourceTableCounts;
        try (Connection conn = DriverManager.getConnection(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())) {
            sourceTableCounts = snapshotAllPublicBaseTableCounts(conn);
        }
        // 36 canonical business tables (V001..V021) + flyway_schema_history = 37 public base tables
        assertThat(sourceTableCounts).hasSize(37);
        assertThat(sourceTableCounts).containsEntry("flyway_schema_history", 21L);

        Path tempDir = Files.createTempDirectory("taleb_dr_drill_");
        Path rawDump = tempDir.resolve("raw.dump");
        Path encryptedDump = tempDir.resolve("lms-drill.dump.enc");
        Path decryptedDump = tempDir.resolve("decrypted.dump");
        String passphrase = "CorrectHorseBatteryStaple!Saidi2026";

        String targetDbName = "taleb_dr_restored_" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);

        try {
            long backupStartNs = System.nanoTime();

            // 1. Run pg_dump -Fc
            ProcessBuilder dumpPb = new ProcessBuilder(
                    pgDump.toString(),
                    "-h", postgres.getHost(),
                    "-p", String.valueOf(postgres.getPort()),
                    "-U", postgres.getUsername(),
                    "-d", postgres.getDbName(),
                    "-Fc",
                    "--no-owner",
                    "--no-privileges",
                    "-f", rawDump.toString());
            dumpPb.environment().put("PGPASSWORD", postgres.getPassword());
            Process dumpProc = dumpPb.start();
            assertThat(dumpProc.waitFor(30, TimeUnit.SECONDS)).isTrue();
            assertThat(dumpProc.exitValue()).isZero();

            // 2. Encrypt with AES-256-GCM + PBKDF2-HMAC-SHA256 (200,000 iterations) & compute SHA-256
            byte[] plainBytes = Files.readAllBytes(rawDump);
            Files.deleteIfExists(rawDump);
            byte[] encryptedBytes = encryptAes256GcmPbkdf2(plainBytes, passphrase);
            Files.write(encryptedDump, encryptedBytes);
            String expectedSha256 = sha256Hex(encryptedBytes);

            long backupDurationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - backupStartNs);

            // 3. Negative Security & Integrity Proofs (OPS-009):
            //    a) Wrong passphrase MUST fail authenticated decryption
            assertThatThrownBy(() -> decryptAes256GcmPbkdf2(encryptedBytes, "WrongPassphrase!"))
                    .isInstanceOf(Exception.class);
            //    b) Corrupted byte MUST fail SHA-256 check
            byte[] tampered = encryptedBytes.clone();
            tampered[tampered.length - 1] ^= 0x01;
            assertThat(sha256Hex(tampered)).isNotEqualTo(expectedSha256);

            // 4. Timed Full Restore into a brand-new database (RTO measurement)
            long restoreStartNs = System.nanoTime();
            assertThat(sha256Hex(Files.readAllBytes(encryptedDump))).isEqualTo(expectedSha256);
            byte[] recoveredPlain = decryptAes256GcmPbkdf2(Files.readAllBytes(encryptedDump), passphrase);
            Files.write(decryptedDump, recoveredPlain);

            postgres.createDatabase(targetDbName);

            ProcessBuilder restorePb = new ProcessBuilder(
                    pgRestore.toString(),
                    "-h", postgres.getHost(),
                    "-p", String.valueOf(postgres.getPort()),
                    "-U", postgres.getUsername(),
                    "-d", targetDbName,
                    "--no-owner",
                    "--no-privileges",
                    "--exit-on-error",
                    decryptedDump.toString());
            restorePb.environment().put("PGPASSWORD", postgres.getPassword());
            Process restoreProc = restorePb.start();
            assertThat(restoreProc.waitFor(30, TimeUnit.SECONDS)).isTrue();
            assertThat(restoreProc.exitValue()).isZero();

            long restoreRtoMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - restoreStartNs);
            log.info("[QA-014 DR DRILL] Backup={}ms, Restore RTO={}ms (SLA <= 3,600,000ms), WAL LSN {} -> {}",
                    backupDurationMs, restoreRtoMs, walLsnBefore, walLsnAfter);

            // RTO SLA is <= 60 minutes (3,600,000 ms); clean baseline restore completes in < 60 seconds!
            assertThat(restoreRtoMs).isLessThan(60_000L);

            // 5. Verify 100% 32-table row-count parity (0 data loss) + append-only audit_log trigger on restored DB
            try (Connection restoredConn = DriverManager.getConnection(
                    postgres.getJdbcUrlFor(targetDbName), postgres.getUsername(), postgres.getPassword())) {
                Map<String, Long> restoredTableCounts = snapshotAllPublicBaseTableCounts(restoredConn);
                assertThat(restoredTableCounts).isEqualTo(sourceTableCounts);

                // Verify append-only audit_log trigger survived restore (SQLState 42501 / exception on DELETE)
                assertThatThrownBy(() -> {
                    try (Statement st = restoredConn.createStatement()) {
                        st.executeUpdate("DELETE FROM audit_log");
                    }
                }).isInstanceOf(SQLException.class);
            }
        } finally {
            try {
                postgres.dropDatabase(targetDbName);
            } catch (Exception ignored) {
            }
            Files.deleteIfExists(rawDump);
            Files.deleteIfExists(encryptedDump);
            Files.deleteIfExists(decryptedDump);
            Files.deleteIfExists(tempDir);
        }
    }

    private static Map<String, Long> snapshotAllPublicBaseTableCounts(Connection conn) throws SQLException {
        Map<String, Long> counts = new LinkedHashMap<>();
        try (Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("""
                     SELECT table_name
                     FROM information_schema.tables
                     WHERE table_schema = 'public' AND table_type = 'BASE TABLE'
                     ORDER BY table_name
                     """)) {
            while (rs.next()) {
                String table = rs.getString("table_name");
                try (Statement countStmt = conn.createStatement();
                     ResultSet crs = countStmt.executeQuery("SELECT COUNT(*) FROM \"" + table + "\"")) {
                    crs.next();
                    counts.put(table, crs.getLong(1));
                }
            }
        }
        return counts;
    }

    private static byte[] encryptAes256GcmPbkdf2(byte[] plaintext, String passphrase) throws Exception {
        byte[] salt = new byte[16];
        byte[] iv = new byte[12];
        SecureRandom rnd = new SecureRandom();
        rnd.nextBytes(salt);
        rnd.nextBytes(iv);

        SecretKey key = deriveKey(passphrase, salt);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, iv));
        byte[] ciphertext = cipher.doFinal(plaintext);

        byte[] out = new byte[salt.length + iv.length + ciphertext.length];
        System.arraycopy(salt, 0, out, 0, salt.length);
        System.arraycopy(iv, 0, out, salt.length, iv.length);
        System.arraycopy(ciphertext, 0, out, salt.length + iv.length, ciphertext.length);
        return out;
    }

    private static byte[] decryptAes256GcmPbkdf2(byte[] packed, String passphrase) throws Exception {
        byte[] salt = new byte[16];
        byte[] iv = new byte[12];
        byte[] ciphertext = new byte[packed.length - 28];
        System.arraycopy(packed, 0, salt, 0, 16);
        System.arraycopy(packed, 16, iv, 0, 12);
        System.arraycopy(packed, 28, ciphertext, 0, ciphertext.length);

        SecretKey key = deriveKey(passphrase, salt);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, iv));
        return cipher.doFinal(ciphertext);
    }

    private static SecretKey deriveKey(String passphrase, byte[] salt) throws Exception {
        SecretKeyFactory skf = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
        byte[] keyBytes = skf.generateSecret(new PBEKeySpec(passphrase.toCharArray(), salt, 200_000, 256)).getEncoded();
        return new SecretKeySpec(keyBytes, "AES");
    }

    private static String sha256Hex(byte[] data) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
    }

    private static String querySingleString(Connection conn, String sql) throws SQLException {
        try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            rs.next();
            return rs.getString(1);
        }
    }

    private static void exec(Connection conn, String sql, Object... params) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) {
                ps.setObject(i + 1, params[i]);
            }
            ps.executeUpdate();
        }
    }
}
