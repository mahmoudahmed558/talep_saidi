package com.elsaidi.TalebSaidi.assessment.domain;

import com.elsaidi.TalebSaidi.common.domain.BaseEntity;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/**
 * Teacher-scoped Question Group aggregate carrying shared defaults ({@code defaultType},
 * {@code defaultDifficulty}, {@code defaultMarks}, {@code tag}, {@code topic}) while allowing
 * individual questions in the group to override any attribute (Wave 06 — ISS-06).
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "question_groups")
public class QuestionGroup extends BaseEntity {

    public static final int MAX_NAME_LENGTH = 200;
    public static final int MAX_TAG_LENGTH = 60;
    public static final int MAX_TOPIC_LENGTH = 100;

    @Column(name = "teacher_id", nullable = false, updatable = false)
    private UUID teacherId;

    @Column(name = "name", nullable = false, length = MAX_NAME_LENGTH)
    private String name;

    @Column(name = "tag", length = MAX_TAG_LENGTH)
    private String tag;

    @Column(name = "topic", length = MAX_TOPIC_LENGTH)
    private String topic;

    @Enumerated(EnumType.STRING)
    @Column(name = "default_type", nullable = false, length = 20)
    private QuestionType defaultType;

    @Enumerated(EnumType.STRING)
    @Column(name = "default_difficulty", nullable = false, length = 10)
    private QuestionDifficulty defaultDifficulty = QuestionDifficulty.MEDIUM;

    @Column(name = "default_marks", nullable = false, precision = 6, scale = 2)
    private BigDecimal defaultMarks = new BigDecimal("1.00");

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 10)
    private QuestionStatus status = QuestionStatus.ACTIVE;

    @Column(name = "created_by", nullable = false, updatable = false)
    private UUID createdBy;

    private QuestionGroup(
            UUID teacherId,
            UUID createdBy,
            String name,
            String tag,
            String topic,
            QuestionType defaultType,
            QuestionDifficulty defaultDifficulty,
            BigDecimal defaultMarks) {
        this.teacherId = Objects.requireNonNull(teacherId, "teacherId must not be null");
        this.createdBy = Objects.requireNonNull(createdBy, "createdBy must not be null");
        this.status = QuestionStatus.ACTIVE;
        applyConfiguration(name, tag, topic, defaultType, defaultDifficulty, defaultMarks);
    }

    public static QuestionGroup create(
            UUID teacherId,
            UUID createdBy,
            String name,
            String tag,
            String topic,
            QuestionType defaultType,
            QuestionDifficulty defaultDifficulty,
            BigDecimal defaultMarks) {
        return new QuestionGroup(teacherId, createdBy, name, tag, topic, defaultType, defaultDifficulty, defaultMarks);
    }

    public void update(
            String name,
            String tag,
            String topic,
            QuestionType defaultType,
            QuestionDifficulty defaultDifficulty,
            BigDecimal defaultMarks) {
        if (this.status != QuestionStatus.ACTIVE) {
            throw new BusinessException(
                    ErrorCode.QUESTION_GROUP_STATE_INVALID,
                    "Archived question groups cannot be updated; restore the group first");
        }
        applyConfiguration(name, tag, topic, defaultType, defaultDifficulty, defaultMarks);
    }

    public void archive() {
        if (this.status == QuestionStatus.ARCHIVED) {
            throw new BusinessException(ErrorCode.QUESTION_GROUP_STATE_INVALID, "Question group is already archived");
        }
        this.status = QuestionStatus.ARCHIVED;
    }

    public void restore() {
        if (this.status == QuestionStatus.ACTIVE) {
            throw new BusinessException(ErrorCode.QUESTION_GROUP_STATE_INVALID, "Question group is already active");
        }
        this.status = QuestionStatus.ACTIVE;
    }

    public boolean isActive() {
        return this.status == QuestionStatus.ACTIVE;
    }

    private void applyConfiguration(
            String rawName,
            String rawTag,
            String rawTopic,
            QuestionType type,
            QuestionDifficulty difficulty,
            BigDecimal marks) {
        if (rawName == null || rawName.isBlank()) {
            throw new BusinessException(ErrorCode.QUESTION_VALIDATION_FAILED, "Question group name must not be blank");
        }
        String cleanName = rawName.trim();
        if (cleanName.length() > MAX_NAME_LENGTH) {
            throw new BusinessException(
                    ErrorCode.QUESTION_VALIDATION_FAILED,
                    "Question group name must not exceed " + MAX_NAME_LENGTH + " characters");
        }

        String cleanTag = null;
        if (rawTag != null && !rawTag.isBlank()) {
            cleanTag = rawTag.trim().toLowerCase(Locale.ROOT);
            if (cleanTag.length() > MAX_TAG_LENGTH) {
                throw new BusinessException(
                        ErrorCode.QUESTION_VALIDATION_FAILED,
                        "Question group tag must not exceed " + MAX_TAG_LENGTH + " characters");
            }
        }

        String cleanTopic = null;
        if (rawTopic != null && !rawTopic.isBlank()) {
            cleanTopic = rawTopic.trim();
            if (cleanTopic.length() > MAX_TOPIC_LENGTH) {
                throw new BusinessException(
                        ErrorCode.QUESTION_VALIDATION_FAILED,
                        "Question group topic must not exceed " + MAX_TOPIC_LENGTH + " characters");
            }
        }

        if (type == null) {
            throw new BusinessException(ErrorCode.QUESTION_VALIDATION_FAILED, "Question group default type is required");
        }

        BigDecimal effectiveMarks = marks != null ? marks : new BigDecimal("1.00");
        BigDecimal scaledMarks = effectiveMarks.setScale(2, RoundingMode.HALF_UP);
        if (scaledMarks.compareTo(BigDecimal.ZERO) <= 0 || scaledMarks.compareTo(Question.MAX_MARKS) > 0) {
            throw new BusinessException(
                    ErrorCode.QUESTION_VALIDATION_FAILED,
                    "Question group default marks must be between 0.01 and " + Question.MAX_MARKS);
        }

        this.name = cleanName;
        this.tag = cleanTag;
        this.topic = cleanTopic;
        this.defaultType = type;
        this.defaultDifficulty = difficulty != null ? difficulty : QuestionDifficulty.MEDIUM;
        this.defaultMarks = scaledMarks;
    }
}
