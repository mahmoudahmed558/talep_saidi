package com.elsaidi.TalebSaidi.enrollment.infrastructure.export;

import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.enrollment.application.EphemeralActivationCodeExportStore;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * AES-256-GCM encrypted ephemeral file-system staging store for one-time printable activation code exports (ENR-004).
 *
 * <p>Binary file layout:
 * <pre>
 * [8 bytes: expiresAtEpochMillis][12 bytes: GCM IV][N bytes: AES-256-GCM ciphertext + 16-byte auth tag]
 * </pre>
 * Associated Authenticated Data (AAD) is {@code batchId + ":" + teacherId}, cryptographically binding
 * every temporary export file to its owning teacher space. On {@link #consume}, the file is atomically
 * decrypted, overwritten with zeroes, and deleted (burn-after-export).</p>
 */
@Slf4j
@Component
public class EncryptedFileSystemExportStore implements EphemeralActivationCodeExportStore {

    private static final String AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int GCM_IV_LENGTH_BYTES = 12;
    private static final int GCM_TAG_LENGTH_BITS = 128;
    private static final String FILE_SUFFIX = ".batch.enc";

    private final Path baseDir;
    private final SecretKey secretKey;
    private final long ttlMinutes;
    private final SecureRandom secureRandom = new SecureRandom();
    private final ConcurrentHashMap<UUID, Object> batchLocks = new ConcurrentHashMap<>();

    public EncryptedFileSystemExportStore(AppProperties appProperties) {
        AppProperties.EnrollmentProperties props = appProperties.getEnrollment();
        this.baseDir = Path.of(props.getExportTempStoragePath()).toAbsolutePath().normalize();
        this.ttlMinutes = Math.max(1, props.getExportTempTtlMinutes());
        this.secretKey = deriveAes256Key(props.getExportEncryptionSecret());
        ensureBaseDirectoryExists();
    }

    @Override
    public void stage(UUID batchId, UUID teacherId, List<String> plaintextCodes, Instant createdAt) {
        Objects.requireNonNull(batchId, "batchId must not be null");
        Objects.requireNonNull(teacherId, "teacherId must not be null");
        Objects.requireNonNull(plaintextCodes, "plaintextCodes must not be null");
        if (plaintextCodes.isEmpty()) {
            return;
        }

        Object lock = batchLocks.computeIfAbsent(batchId, k -> new Object());
        synchronized (lock) {
            ensureBaseDirectoryExists();
            Instant expiry = (createdAt != null ? createdAt : Instant.now()).plus(ttlMinutes, ChronoUnit.MINUTES);
            byte[] plainBytes = String.join("\n", plaintextCodes).getBytes(StandardCharsets.UTF_8);
            byte[] iv = new byte[GCM_IV_LENGTH_BYTES];
            secureRandom.nextBytes(iv);

            try {
                Cipher cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION);
                cipher.init(Cipher.ENCRYPT_MODE, secretKey, new GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv));
                cipher.updateAAD(buildAad(batchId, teacherId));
                byte[] ciphertext = cipher.doFinal(plainBytes);

                ByteBuffer buffer = ByteBuffer.allocate(Long.BYTES + GCM_IV_LENGTH_BYTES + ciphertext.length);
                buffer.putLong(expiry.toEpochMilli());
                buffer.put(iv);
                buffer.put(ciphertext);

                Path target = resolveSafePath(batchId);
                Files.write(target, buffer.array(),
                        StandardOpenOption.CREATE,
                        StandardOpenOption.TRUNCATE_EXISTING,
                        StandardOpenOption.WRITE);
            } catch (GeneralSecurityException | IOException ex) {
                throw new IllegalStateException("Failed to stage encrypted temporary activation code export", ex);
            } finally {
                Arrays.fill(plainBytes, (byte) 0);
            }
        }
    }

    @Override
    public Optional<List<String>> consume(UUID batchId, UUID teacherId, Instant now) {
        Objects.requireNonNull(batchId, "batchId must not be null");
        Objects.requireNonNull(teacherId, "teacherId must not be null");
        Instant effectiveNow = now != null ? now : Instant.now();

        Object lock = batchLocks.computeIfAbsent(batchId, k -> new Object());
        synchronized (lock) {
            Path target = resolveSafePath(batchId);
            if (!Files.exists(target) || !Files.isRegularFile(target)) {
                return Optional.empty();
            }

            byte[] raw;
            try {
                raw = Files.readAllBytes(target);
            } catch (IOException ex) {
                log.warn("Failed to read staged export file for batchId={}", batchId, ex);
                return Optional.empty();
            }

            if (raw.length <= Long.BYTES + GCM_IV_LENGTH_BYTES) {
                secureDelete(target);
                batchLocks.remove(batchId);
                return Optional.empty();
            }

            ByteBuffer buffer = ByteBuffer.wrap(raw);
            long expiresAtMillis = buffer.getLong();
            if (effectiveNow.toEpochMilli() > expiresAtMillis) {
                secureDelete(target);
                batchLocks.remove(batchId);
                return Optional.empty();
            }

            byte[] iv = new byte[GCM_IV_LENGTH_BYTES];
            buffer.get(iv);
            byte[] ciphertext = new byte[buffer.remaining()];
            buffer.get(ciphertext);

            byte[] plainBytes = null;
            try {
                Cipher cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION);
                cipher.init(Cipher.DECRYPT_MODE, secretKey, new GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv));
                cipher.updateAAD(buildAad(batchId, teacherId));
                plainBytes = cipher.doFinal(ciphertext);

                // Burn-after-export: permanently wipe & delete temp file BEFORE returning plaintext
                secureDelete(target);
                batchLocks.remove(batchId);

                String joined = new String(plainBytes, StandardCharsets.UTF_8);
                if (joined.isBlank()) {
                    return Optional.empty();
                }
                return Optional.of(List.of(joined.split("\n")));
            } catch (GeneralSecurityException ex) {
                // Wrong teacherId (AAD mismatch) or tampered file — do NOT delete on cross-tenant probe!
                log.warn("Encrypted export authentication failed for batchId={}", batchId);
                return Optional.empty();
            } finally {
                if (plainBytes != null) {
                    Arrays.fill(plainBytes, (byte) 0);
                }
            }
        }
    }

    @Override
    public void discard(UUID batchId) {
        if (batchId == null) {
            return;
        }
        Object lock = batchLocks.computeIfAbsent(batchId, k -> new Object());
        synchronized (lock) {
            secureDelete(resolveSafePath(batchId));
            batchLocks.remove(batchId);
        }
    }

    @Override
    public int purgeExpired(Instant now) {
        if (!Files.isDirectory(baseDir)) {
            return 0;
        }
        Instant effectiveNow = now != null ? now : Instant.now();
        int purged = 0;
        try (Stream<Path> files = Files.list(baseDir)) {
            List<Path> candidates = files
                    .filter(p -> p.getFileName().toString().endsWith(FILE_SUFFIX))
                    .toList();
            for (Path file : candidates) {
                try {
                    byte[] header = Files.readAllBytes(file);
                    if (header.length < Long.BYTES) {
                        secureDelete(file);
                        purged++;
                        continue;
                    }
                    long expiresAtMillis = ByteBuffer.wrap(header, 0, Long.BYTES).getLong();
                    if (effectiveNow.toEpochMilli() > expiresAtMillis) {
                        secureDelete(file);
                        purged++;
                    }
                } catch (IOException ignored) {
                    // File may have been consumed concurrently
                }
            }
        } catch (IOException ex) {
            log.warn("Error sweeping expired activation code export files", ex);
        }
        return purged;
    }

    @Scheduled(fixedDelayString = "300000")
    public void scheduledPurgeExpired() {
        int purged = purgeExpired(Instant.now());
        if (purged > 0) {
            log.info("ENROLLMENT_EVENT=TEMP_EXPORT_FILES_PURGED count={}", purged);
        }
    }

    Path resolveSafePath(UUID batchId) {
        Path resolved = baseDir.resolve(batchId.toString() + FILE_SUFFIX).normalize();
        if (!resolved.startsWith(baseDir)) {
            throw new SecurityException("Path traversal detected in temporary export storage");
        }
        return resolved;
    }

    private void ensureBaseDirectoryExists() {
        try {
            Files.createDirectories(baseDir);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to initialize temporary export storage directory", ex);
        }
    }

    private void secureDelete(Path path) {
        try {
            if (Files.exists(path) && Files.isRegularFile(path)) {
                long size = Files.size(path);
                if (size > 0 && size <= 10_000_000L) {
                    byte[] zeroes = new byte[(int) size];
                    Files.write(path, zeroes, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
                }
                Files.deleteIfExists(path);
            }
        } catch (IOException ex) {
            log.warn("Failed to securely delete temporary export file={}", path.getFileName(), ex);
        }
    }

    private static byte[] buildAad(UUID batchId, UUID teacherId) {
        return (batchId.toString() + ":" + teacherId.toString()).getBytes(StandardCharsets.UTF_8);
    }

    private static SecretKey deriveAes256Key(String secret) {
        try {
            MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
            byte[] keyBytes = sha256.digest(secret.getBytes(StandardCharsets.UTF_8));
            return new SecretKeySpec(keyBytes, "AES");
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("SHA-256 unavailable for AES-256 key derivation", ex);
        }
    }
}
