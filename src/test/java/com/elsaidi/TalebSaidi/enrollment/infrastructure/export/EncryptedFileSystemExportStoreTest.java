package com.elsaidi.TalebSaidi.enrollment.infrastructure.export;

import com.elsaidi.TalebSaidi.common.config.AppProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("EncryptedFileSystemExportStore Unit Tests (ENR-004)")
class EncryptedFileSystemExportStoreTest {

    @TempDir
    Path tempDir;

    private EncryptedFileSystemExportStore store;

    @BeforeEach
    void setUp() {
        AppProperties props = new AppProperties();
        props.getEnrollment().setExportTempStoragePath(tempDir.toString());
        props.getEnrollment().setExportTempTtlMinutes(15);
        props.getEnrollment().setExportEncryptionSecret("unit-test-aes-gcm-secret-key-2026");
        store = new EncryptedFileSystemExportStore(props);
    }

    @Test
    @DisplayName("Stages AES-256-GCM encrypted file (no plaintext on disk), burns after one-time consume, and blocks second export")
    void stageAndConsume_encryptsOnDiskAndBurnsAfterExport() throws Exception {
        UUID batchId = UUID.randomUUID();
        UUID teacherId = UUID.randomUUID();
        List<String> codes = List.of("QWER-TYUI-OPAS-DFGH", "ZXCV-BNMJ-KLPQ-2345");
        Instant now = Instant.now();

        store.stage(batchId, teacherId, codes, now);

        Path encryptedFile = store.resolveSafePath(batchId);
        assertThat(Files.exists(encryptedFile)).isTrue();

        // Raw file bytes on disk MUST NEVER contain plaintext activation codes
        byte[] rawOnDisk = Files.readAllBytes(encryptedFile);
        String rawAsText = new String(rawOnDisk, StandardCharsets.ISO_8859_1);
        assertThat(rawAsText).doesNotContain("QWER-TYUI-OPAS-DFGH");
        assertThat(rawAsText).doesNotContain("ZXCV-BNMJ-KLPQ-2345");

        // First consume by owning teacher succeeds and deletes the temp file
        Optional<List<String>> consumed = store.consume(batchId, teacherId, now.plusSeconds(30));
        assertThat(consumed).isPresent();
        assertThat(consumed.get()).containsExactlyElementsOf(codes);
        assertThat(Files.exists(encryptedFile)).isFalse();

        // Second consume MUST return empty (burn-after-export)
        assertThat(store.consume(batchId, teacherId, now.plusSeconds(40))).isEmpty();
    }

    @Test
    @DisplayName("Cross-tenant teacherId fails AES-GCM AAD verification without destroying the rightful owner's staged export")
    void consume_withWrongTeacherIdFailsWithoutDeletingOwnerFile() {
        UUID batchId = UUID.randomUUID();
        UUID teacherA = UUID.randomUUID();
        UUID teacherB = UUID.randomUUID();
        List<String> codes = List.of("AAAA-BBBB-CCCC-DDDD");
        Instant now = Instant.now();

        store.stage(batchId, teacherA, codes, now);

        // Teacher B probe fails cleanly
        assertThat(store.consume(batchId, teacherB, now.plusSeconds(5))).isEmpty();
        assertThat(Files.exists(store.resolveSafePath(batchId))).isTrue();

        // Teacher A can still consume their own batch
        Optional<List<String>> ownerResult = store.consume(batchId, teacherA, now.plusSeconds(10));
        assertThat(ownerResult).contains(codes);
    }

    @Test
    @DisplayName("Expired temporary export files cannot be consumed and are swept by purgeExpired")
    void expiredFiles_areRejectedAndPurged() {
        UUID expiredBatch = UUID.randomUUID();
        UUID activeBatch = UUID.randomUUID();
        UUID teacherId = UUID.randomUUID();
        Instant created = Instant.now();

        store.stage(expiredBatch, teacherId, List.of("1111-2222-3333-4444"), created);
        store.stage(activeBatch, teacherId, List.of("5555-6666-7777-8888"), created.plus(10, ChronoUnit.MINUTES));

        // 16 minutes after first batch creation: expiredBatch is past 15-min TTL, activeBatch still valid
        Instant checkTime = created.plus(16, ChronoUnit.MINUTES);
        assertThat(store.consume(expiredBatch, teacherId, checkTime)).isEmpty();
        assertThat(Files.exists(store.resolveSafePath(expiredBatch))).isFalse();

        // Re-stage an expired batch to verify purgeExpired sweeps only expired files
        UUID expiredBatch2 = UUID.randomUUID();
        store.stage(expiredBatch2, teacherId, List.of("9999-8888-7777-6666"), created);
        int purged = store.purgeExpired(checkTime);
        assertThat(purged).isEqualTo(1);
        assertThat(Files.exists(store.resolveSafePath(expiredBatch2))).isFalse();
        assertThat(Files.exists(store.resolveSafePath(activeBatch))).isTrue();
    }
}
