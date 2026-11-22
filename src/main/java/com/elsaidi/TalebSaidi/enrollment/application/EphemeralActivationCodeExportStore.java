package com.elsaidi.TalebSaidi.enrollment.application;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Ephemeral, encrypted temporary storage for freshly minted activation code batches awaiting
 * one-time printable CSV/PDF export (ENR-004).
 *
 * <p><strong>Security invariants:</strong>
 * <ul>
 *   <li>Plaintext codes are NEVER written unencrypted to disk or stored in the database.</li>
 *   <li>Each staged batch is cryptographically bound to {@code (batchId, teacherId)} and expires after TTL.</li>
 *   <li>{@link #consume(UUID, UUID, Instant)} atomically retrieves and destroys the temporary artifact
 *       so codes cannot be re-exported or re-displayed after export (BR-05, ENR-002, ENR-004).</li>
 * </ul>
 * </p>
 */
public interface EphemeralActivationCodeExportStore {

    /**
     * Encrypts and stages plaintext codes in a temporary file for a short export window.
     */
    void stage(UUID batchId, UUID teacherId, List<String> plaintextCodes, Instant createdAt);

    /**
     * Atomically decrypts, returns, and permanently destroys the temporary export file for the batch.
     * Returns {@link Optional#empty()} if already exported, expired, or bound to another teacher.
     */
    Optional<List<String>> consume(UUID batchId, UUID teacherId, Instant now);

    /**
     * Immediately destroys a staged file without returning its contents (e.g. after direct create-and-export).
     */
    void discard(UUID batchId);

    /**
     * Sweeps and securely deletes any expired temporary export files.
     */
    int purgeExpired(Instant now);
}
