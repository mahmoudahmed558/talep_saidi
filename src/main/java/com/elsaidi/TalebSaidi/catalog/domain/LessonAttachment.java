package com.elsaidi.TalebSaidi.catalog.domain;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.UuidGenerator;

import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Downloadable/viewable study resource (PDF, handout, summary image) linked to a {@link Lesson} (CAT-003).
 * Mapped to {@code lesson_attachments} in V002__catalog.sql.
 *
 * <p>Stores opaque storage object keys ({@code fileKey}) rather than public URLs so short-lived
 * signed download URLs can be enforced in MED-008.</p>
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "lesson_attachments")
public class LessonAttachment {

    public static final long MAX_SIZE_BYTES = 52_428_800L; // 50 MB

    private static final Set<String> ALLOWED_CONTENT_TYPES = Set.of(
            "application/pdf",
            "image/png",
            "image/jpeg",
            "image/webp",
            "text/plain",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/vnd.openxmlformats-officedocument.presentationml.presentation"
    );

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @Column(name = "lesson_id", nullable = false, updatable = false)
    private UUID lessonId;

    @Column(name = "file_key", nullable = false, length = 300)
    private String fileKey;

    @Column(name = "file_name", nullable = false, length = 200)
    private String fileName;

    @Column(name = "content_type", nullable = false, length = 100)
    private String contentType;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    private LessonAttachment(
            UUID lessonId,
            String fileKey,
            String fileName,
            String contentType,
            long sizeBytes) {
        this.lessonId = Objects.requireNonNull(lessonId, "lessonId must not be null");
        this.fileKey = validateFileKey(fileKey);
        this.fileName = validateFileName(fileName);
        this.contentType = validateContentType(contentType);
        this.sizeBytes = validateSizeBytes(sizeBytes);
        this.createdAt = Instant.now();
    }

    public static LessonAttachment create(
            UUID lessonId,
            String fileKey,
            String fileName,
            String contentType,
            long sizeBytes) {
        return new LessonAttachment(lessonId, fileKey, fileName, contentType, sizeBytes);
    }

    private static String validateFileKey(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Attachment fileKey must not be blank");
        }
        String trimmed = rawKey.trim();
        if (trimmed.length() > 300) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Attachment fileKey cannot exceed 300 characters");
        }
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (trimmed.startsWith("/") || trimmed.contains("..") || trimmed.contains("\\")
                || lower.startsWith("http://") || lower.startsWith("https://")
                || lower.startsWith("javascript:") || lower.startsWith("data:")) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED,
                    "Attachment fileKey must be a safe relative storage key without path traversal or raw URLs"
            );
        }
        return trimmed;
    }

    private static String validateFileName(String rawName) {
        if (rawName == null || rawName.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Attachment fileName must not be blank");
        }
        String trimmed = rawName.trim();
        if (trimmed.length() > 200) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Attachment fileName cannot exceed 200 characters");
        }
        if (trimmed.contains("/") || trimmed.contains("\\") || trimmed.contains("..")) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Attachment fileName must not contain path separators");
        }
        return trimmed;
    }

    private static String validateContentType(String rawType) {
        if (rawType == null || rawType.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Attachment contentType must not be blank");
        }
        String normalized = rawType.trim().toLowerCase(Locale.ROOT);
        if (!ALLOWED_CONTENT_TYPES.contains(normalized)) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED,
                    "Unsupported attachment contentType '" + normalized + "'. Allowed types: PDF, PNG, JPEG, WEBP, TXT, DOCX, PPTX"
            );
        }
        return normalized;
    }

    private static long validateSizeBytes(long sizeBytes) {
        if (sizeBytes < 0 || sizeBytes > MAX_SIZE_BYTES) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED,
                    "Attachment sizeBytes must be between 0 and " + MAX_SIZE_BYTES + " bytes"
            );
        }
        return sizeBytes;
    }
}
