package com.elsaidi.TalebSaidi.assessment.domain;

import com.elsaidi.TalebSaidi.common.domain.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Tenant-scoped idempotency ledger entry for atomic bulk question creation (Wave 06 — ISS-06).
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "question_batch_imports")
public class QuestionBatchImportRecord extends BaseEntity {

    public static final int MAX_IDEMPOTENCY_KEY_LENGTH = 120;

    @Column(name = "teacher_id", nullable = false, updatable = false)
    private UUID teacherId;

    @Column(name = "idempotency_key", nullable = false, updatable = false, length = MAX_IDEMPOTENCY_KEY_LENGTH)
    private String idempotencyKey;

    @Column(name = "group_id", updatable = false)
    private UUID groupId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "question_ids", nullable = false, updatable = false, columnDefinition = "jsonb")
    private List<UUID> questionIds = new ArrayList<>();

    @Column(name = "created_by", nullable = false, updatable = false)
    private UUID createdBy;

    private QuestionBatchImportRecord(
            UUID teacherId,
            String idempotencyKey,
            UUID groupId,
            List<UUID> questionIds,
            UUID createdBy) {
        this.teacherId = Objects.requireNonNull(teacherId, "teacherId must not be null");
        this.idempotencyKey = Objects.requireNonNull(idempotencyKey, "idempotencyKey must not be null");
        this.groupId = groupId;
        this.questionIds = new ArrayList<>(Objects.requireNonNull(questionIds, "questionIds must not be null"));
        this.createdBy = Objects.requireNonNull(createdBy, "createdBy must not be null");
    }

    public static QuestionBatchImportRecord create(
            UUID teacherId,
            String idempotencyKey,
            UUID groupId,
            List<UUID> questionIds,
            UUID createdBy) {
        return new QuestionBatchImportRecord(teacherId, idempotencyKey, groupId, questionIds, createdBy);
    }

    public List<UUID> getQuestionIds() {
        return Collections.unmodifiableList(this.questionIds);
    }
}
