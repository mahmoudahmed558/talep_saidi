package com.elsaidi.TalebSaidi.enrollment.domain;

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
import java.util.Objects;
import java.util.UUID;

/**
 * Immutable batch header representing a set of single-use activation codes issued by a teacher
 * for a specific course (V003__enrollment_learning.sql, ENR-002, BR-05).
 */
@Entity
@Table(name = "activation_code_batches")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ActivationCodeBatch {

    public static final int MAX_NOTE_LENGTH = 200;

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "teacher_id", nullable = false, updatable = false)
    private UUID teacherId;

    @Column(name = "course_id", nullable = false, updatable = false)
    private UUID courseId;

    @Column(name = "quantity", nullable = false, updatable = false)
    private int quantity;

    @Column(name = "expires_at", updatable = false)
    private Instant expiresAt;

    @Column(name = "note", length = MAX_NOTE_LENGTH, updatable = false)
    private String note;

    @Column(name = "created_by", nullable = false, updatable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    private ActivationCodeBatch(
            UUID teacherId,
            UUID courseId,
            int quantity,
            Instant expiresAt,
            String note,
            UUID createdBy,
            Instant createdAt) {
        this.teacherId = Objects.requireNonNull(teacherId, "teacherId must not be null");
        this.courseId = Objects.requireNonNull(courseId, "courseId must not be null");
        this.createdBy = Objects.requireNonNull(createdBy, "createdBy must not be null");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt must not be null");

        if (quantity < ActivationCodeGenerator.MIN_QUANTITY || quantity > ActivationCodeGenerator.MAX_QUANTITY) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED,
                    "Batch quantity must be between " + ActivationCodeGenerator.MIN_QUANTITY
                            + " and " + ActivationCodeGenerator.MAX_QUANTITY);
        }
        if (expiresAt != null && !expiresAt.isAfter(createdAt)) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED,
                    "Batch expiration timestamp must be strictly in the future");
        }
        String trimmedNote = (note != null && !note.isBlank()) ? note.trim() : null;
        if (trimmedNote != null && trimmedNote.length() > MAX_NOTE_LENGTH) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED,
                    "Batch note cannot exceed " + MAX_NOTE_LENGTH + " characters");
        }

        this.quantity = quantity;
        this.expiresAt = expiresAt;
        this.note = trimmedNote;
    }

    public static ActivationCodeBatch create(
            UUID teacherId,
            UUID courseId,
            int quantity,
            Instant expiresAt,
            String note,
            UUID createdBy,
            Instant now) {
        return new ActivationCodeBatch(
                teacherId,
                courseId,
                quantity,
                expiresAt,
                note,
                createdBy,
                now != null ? now : Instant.now()
        );
    }

    public boolean isExpired(Instant now) {
        Objects.requireNonNull(now, "now must not be null");
        return expiresAt != null && !now.isBefore(expiresAt);
    }
}
