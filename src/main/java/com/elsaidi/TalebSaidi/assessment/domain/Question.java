package com.elsaidi.TalebSaidi.assessment.domain;

import com.elsaidi.TalebSaidi.common.domain.BaseEntity;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Question Bank aggregate root supporting {@code MCQ_SINGLE}, {@code MCQ_MULTI}, {@code TRUE_FALSE},
 * and {@code ESSAY} questions with server-side answer key isolation, explanation policies, scoring
 * metadata, and optimistic versioning (V004__assessment.sql + V014, ASM-001, ASM-002).
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "questions")
public class Question extends BaseEntity {

    public static final int MIN_MCQ_OPTIONS = 2;
    public static final int MAX_MCQ_OPTIONS = 6;
    public static final int EXACT_TRUE_FALSE_OPTIONS = 2;
    public static final int MAX_TAGS = 10;
    public static final int MAX_TAG_LENGTH = 40;
    public static final int MAX_PROMPT_LENGTH = 10_000;
    public static final int MAX_OPTION_LENGTH = 2_000;
    public static final int MAX_EXPLANATION_LENGTH = 5_000;
    public static final int MAX_IMAGE_KEY_LENGTH = 300;
    public static final int MAX_TOPIC_LENGTH = 100;
    public static final int MAX_SUBJECT_LENGTH = 100;
    public static final BigDecimal MAX_MARKS = new BigDecimal("9999.99");

    @Column(name = "teacher_id", nullable = false, updatable = false)
    private UUID teacherId;

    @Column(name = "group_id")
    private UUID groupId;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 20)
    private QuestionType type;

    @Column(name = "text", nullable = false, columnDefinition = "TEXT")
    private String text;

    @Column(name = "image_key", length = 300)
    private String imageKey;

    @Column(name = "marks", nullable = false, precision = 6, scale = 2)
    private BigDecimal marks;

    @Column(name = "explanation", columnDefinition = "TEXT")
    private String explanation;

    @Enumerated(EnumType.STRING)
    @Column(name = "explanation_policy", nullable = false, length = 25)
    private ExplanationPolicy explanationPolicy = ExplanationPolicy.AFTER_RESULTS_RELEASE;

    @Column(name = "topic", length = 100)
    private String topic;

    @Column(name = "subject", length = 100)
    private String subject;

    @Enumerated(EnumType.STRING)
    @Column(name = "difficulty", nullable = false, length = 10)
    private QuestionDifficulty difficulty = QuestionDifficulty.MEDIUM;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "tags", nullable = false, columnDefinition = "jsonb")
    private List<String> tags = new ArrayList<>();

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 10)
    private QuestionStatus status = QuestionStatus.ACTIVE;

    @Column(name = "created_by", nullable = false, updatable = false)
    private UUID createdBy;

    @OneToMany(mappedBy = "question", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    @OrderBy("sortOrder ASC")
    private List<QuestionOption> options = new ArrayList<>();

    private Question(
            UUID teacherId,
            UUID createdBy,
            UUID groupId,
            QuestionType type,
            String prompt,
            String imageKey,
            BigDecimal marks,
            String explanation,
            ExplanationPolicy explanationPolicy,
            String topic,
            String subject,
            QuestionDifficulty difficulty,
            List<String> tags,
            List<QuestionOptionDraft> optionDrafts) {
        this.teacherId = Objects.requireNonNull(teacherId, "teacherId must not be null");
        this.createdBy = Objects.requireNonNull(createdBy, "createdBy must not be null");
        this.groupId = groupId;
        this.status = QuestionStatus.ACTIVE;
        applyContent(type, prompt, imageKey, marks, explanation, explanationPolicy, topic, subject, difficulty, tags, optionDrafts);
    }

    /**
     * Factory method creating a validated Question Bank item across any supported {@link QuestionType}.
     */
    public static Question create(
            UUID teacherId,
            UUID createdBy,
            QuestionType type,
            String prompt,
            String imageKey,
            BigDecimal marks,
            String explanation,
            ExplanationPolicy explanationPolicy,
            String topic,
            String subject,
            QuestionDifficulty difficulty,
            List<String> tags,
            List<QuestionOptionDraft> optionDrafts) {
        return create(
                teacherId,
                createdBy,
                null,
                type,
                prompt,
                imageKey,
                marks,
                explanation,
                explanationPolicy,
                topic,
                subject,
                difficulty,
                tags,
                optionDrafts
        );
    }

    /**
     * Factory method creating a validated Question Bank item optionally linked to a {@link QuestionGroup}.
     */
    public static Question create(
            UUID teacherId,
            UUID createdBy,
            UUID groupId,
            QuestionType type,
            String prompt,
            String imageKey,
            BigDecimal marks,
            String explanation,
            ExplanationPolicy explanationPolicy,
            String topic,
            String subject,
            QuestionDifficulty difficulty,
            List<String> tags,
            List<QuestionOptionDraft> optionDrafts) {
        return new Question(
                teacherId,
                createdBy,
                groupId,
                type,
                prompt,
                imageKey,
                marks,
                explanation,
                explanationPolicy,
                topic,
                subject,
                difficulty,
                tags,
                optionDrafts
        );
    }

    public void assignGroup(UUID groupId) {
        if (this.status != QuestionStatus.ACTIVE) {
            throw new BusinessException(
                    ErrorCode.QUESTION_STATE_INVALID,
                    "Archived questions cannot be updated; restore the question first");
        }
        this.groupId = groupId;
    }

    /**
     * Updates an ACTIVE Question Bank item in place, validating all type/option/marks invariants.
     * Archived questions must be restored before editing.
     */
    public void update(
            QuestionType type,
            String prompt,
            String imageKey,
            BigDecimal marks,
            String explanation,
            ExplanationPolicy explanationPolicy,
            String topic,
            String subject,
            QuestionDifficulty difficulty,
            List<String> tags,
            List<QuestionOptionDraft> optionDrafts) {
        if (this.status != QuestionStatus.ACTIVE) {
            throw new BusinessException(
                    ErrorCode.QUESTION_STATE_INVALID,
                    "Archived questions cannot be updated; restore the question first");
        }
        applyContent(type, prompt, imageKey, marks, explanation, explanationPolicy, topic, subject, difficulty, tags, optionDrafts);
    }

    /**
     * Soft-archives the question so it no longer appears in active bank selection while preserving past exam snapshots (BR-07).
     */
    public void archive() {
        if (this.status == QuestionStatus.ARCHIVED) {
            throw new BusinessException(ErrorCode.QUESTION_STATE_INVALID, "Question is already archived");
        }
        this.status = QuestionStatus.ARCHIVED;
    }

    /**
     * Restores an archived question back to ACTIVE state.
     */
    public void restore() {
        if (this.status == QuestionStatus.ACTIVE) {
            throw new BusinessException(ErrorCode.QUESTION_STATE_INVALID, "Question is already active");
        }
        this.status = QuestionStatus.ACTIVE;
    }

    public boolean isActive() {
        return this.status == QuestionStatus.ACTIVE;
    }

    public boolean isArchived() {
        return this.status == QuestionStatus.ARCHIVED;
    }

    public List<QuestionOption> getOptions() {
        return Collections.unmodifiableList(this.options);
    }

    public List<String> getTags() {
        return Collections.unmodifiableList(this.tags);
    }

    /**
     * Computes immutable server-side scoring metadata for exam assembly and auto/manual grading (ASM-001).
     */
    public QuestionScoringMetadata getScoringMetadata() {
        ScoringMode mode = switch (this.type) {
            case MCQ_SINGLE, TRUE_FALSE -> ScoringMode.EXACT_SINGLE_MATCH;
            case MCQ_MULTI -> ScoringMode.EXACT_MULTI_MATCH;
            case ESSAY -> ScoringMode.MANUAL_RUBRIC;
        };
        int correctCount = (int) this.options.stream().filter(QuestionOption::isCorrect).count();
        return new QuestionScoringMetadata(
                this.type,
                mode,
                this.marks,
                this.type.isAutoGradable(),
                this.type.requiresManualGrading(),
                this.options.size(),
                correctCount,
                this.explanationPolicy
        );
    }

    /**
     * Builds a strictly student-safe projection during an active exam attempt:
     * NEVER exposes {@code isCorrect} flags or {@code explanation} (ASM-001).
     */
    public StudentQuestionProjection toStudentProjection() {
        return toStudentReviewProjection(false, false);
    }

    /**
     * Builds a student-safe review projection enforcing {@link ExplanationPolicy} (ASM-001).
     * Options NEVER carry {@code isCorrect}.
     */
    public StudentQuestionProjection toStudentReviewProjection(boolean attemptSubmitted, boolean resultsReleased) {
        List<StudentQuestionProjection.StudentOptionProjection> safeOptions = this.options.stream()
                .map(opt -> new StudentQuestionProjection.StudentOptionProjection(
                        opt.getId(),
                        opt.getText(),
                        opt.getSortOrder()))
                .toList();
        String visibleExplanation = this.explanationPolicy.isVisibleToStudent(attemptSubmitted, resultsReleased)
                ? this.explanation
                : null;
        return new StudentQuestionProjection(
                this.getId(),
                this.type,
                this.text,
                this.imageKey,
                this.marks,
                safeOptions,
                visibleExplanation
        );
    }

    private void applyContent(
            QuestionType type,
            String prompt,
            String imageKey,
            BigDecimal marks,
            String explanation,
            ExplanationPolicy explanationPolicy,
            String topic,
            String subject,
            QuestionDifficulty difficulty,
            List<String> tags,
            List<QuestionOptionDraft> optionDrafts) {
        if (type == null) {
            throw new BusinessException(ErrorCode.QUESTION_VALIDATION_FAILED, "Question type is required");
        }
        String cleanPrompt = validateRequiredText(prompt, "Question prompt", MAX_PROMPT_LENGTH);
        BigDecimal cleanMarks = validateMarks(marks);
        String cleanImageKey = validateOptionalImageKey(imageKey);
        String cleanExplanation = validateOptionalText(explanation, "Explanation", MAX_EXPLANATION_LENGTH);
        String cleanTopic = validateOptionalText(topic, "Topic", MAX_TOPIC_LENGTH);
        String cleanSubject = validateOptionalText(subject, "Subject", MAX_SUBJECT_LENGTH);
        ExplanationPolicy cleanPolicy = explanationPolicy != null
                ? explanationPolicy
                : ExplanationPolicy.AFTER_RESULTS_RELEASE;
        QuestionDifficulty cleanDifficulty = difficulty != null ? difficulty : QuestionDifficulty.MEDIUM;
        List<String> cleanTags = validateAndNormalizeTags(tags);
        List<QuestionOptionDraft> validatedOptions = validateOptionsForType(type, optionDrafts);

        this.type = type;
        this.text = cleanPrompt;
        this.imageKey = cleanImageKey;
        this.marks = cleanMarks;
        this.explanation = cleanExplanation;
        this.explanationPolicy = cleanPolicy;
        this.topic = cleanTopic;
        this.subject = cleanSubject;
        this.difficulty = cleanDifficulty;
        this.tags = new ArrayList<>(cleanTags);

        this.options.clear();
        for (int i = 0; i < validatedOptions.size(); i++) {
            QuestionOptionDraft draft = validatedOptions.get(i);
            this.options.add(new QuestionOption(this, draft.text(), draft.correct(), i));
        }
    }

    private static List<QuestionOptionDraft> validateOptionsForType(
            QuestionType type,
            List<QuestionOptionDraft> rawDrafts) {
        List<QuestionOptionDraft> drafts = rawDrafts == null ? List.of() : rawDrafts;

        if (type == QuestionType.ESSAY) {
            if (!drafts.isEmpty()) {
                throw new BusinessException(
                        ErrorCode.QUESTION_VALIDATION_FAILED,
                        "ESSAY questions must not contain answer options");
            }
            return List.of();
        }

        // Normalize and sort drafts deterministically
        List<QuestionOptionDraft> normalized = new ArrayList<>(drafts.size());
        Set<String> seenLower = new LinkedHashSet<>();
        for (int i = 0; i < drafts.size(); i++) {
            QuestionOptionDraft d = drafts.get(i);
            if (d == null) {
                throw new BusinessException(ErrorCode.QUESTION_VALIDATION_FAILED, "Option entry must not be null");
            }
            String cleanText = validateRequiredText(d.text(), "Option text", MAX_OPTION_LENGTH);
            String dedupKey = cleanText.toLowerCase(Locale.ROOT);
            if (!seenLower.add(dedupKey)) {
                throw new BusinessException(
                        ErrorCode.QUESTION_VALIDATION_FAILED,
                        "Question options must be unique (duplicate option text detected)");
            }
            int order = d.sortOrder() != null ? d.sortOrder() : i;
            if (order < 0) {
                throw new BusinessException(ErrorCode.QUESTION_VALIDATION_FAILED, "Option sortOrder cannot be negative");
            }
            normalized.add(new QuestionOptionDraft(cleanText, d.correct(), order));
        }

        normalized.sort(Comparator.comparingInt(QuestionOptionDraft::sortOrder));

        long correctCount = normalized.stream().filter(QuestionOptionDraft::correct).count();

        switch (type) {
            case MCQ_SINGLE -> {
                if (normalized.size() < MIN_MCQ_OPTIONS || normalized.size() > MAX_MCQ_OPTIONS) {
                    throw new BusinessException(
                            ErrorCode.QUESTION_VALIDATION_FAILED,
                            "MCQ_SINGLE questions must have between " + MIN_MCQ_OPTIONS + " and " + MAX_MCQ_OPTIONS + " options");
                }
                if (correctCount != 1) {
                    throw new BusinessException(
                            ErrorCode.QUESTION_VALIDATION_FAILED,
                            "MCQ_SINGLE questions must have exactly 1 correct option");
                }
            }
            case MCQ_MULTI -> {
                if (normalized.size() < MIN_MCQ_OPTIONS || normalized.size() > MAX_MCQ_OPTIONS) {
                    throw new BusinessException(
                            ErrorCode.QUESTION_VALIDATION_FAILED,
                            "MCQ_MULTI questions must have between " + MIN_MCQ_OPTIONS + " and " + MAX_MCQ_OPTIONS + " options");
                }
                if (correctCount < 1) {
                    throw new BusinessException(
                            ErrorCode.QUESTION_VALIDATION_FAILED,
                            "MCQ_MULTI questions must have at least 1 correct option");
                }
            }
            case TRUE_FALSE -> {
                if (normalized.size() != EXACT_TRUE_FALSE_OPTIONS) {
                    throw new BusinessException(
                            ErrorCode.QUESTION_VALIDATION_FAILED,
                            "TRUE_FALSE questions must have exactly 2 options");
                }
                if (correctCount != 1) {
                    throw new BusinessException(
                            ErrorCode.QUESTION_VALIDATION_FAILED,
                            "TRUE_FALSE questions must have exactly 1 correct option");
                }
            }
            case ESSAY -> {
                // Already handled above
            }
        }

        return normalized;
    }

    private static BigDecimal validateMarks(BigDecimal marks) {
        if (marks == null) {
            throw new BusinessException(ErrorCode.QUESTION_VALIDATION_FAILED, "Question marks are required");
        }
        BigDecimal scaled = marks.setScale(2, RoundingMode.HALF_UP);
        if (scaled.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException(ErrorCode.QUESTION_VALIDATION_FAILED, "Question marks must be greater than 0");
        }
        if (scaled.compareTo(MAX_MARKS) > 0) {
            throw new BusinessException(ErrorCode.QUESTION_VALIDATION_FAILED, "Question marks must not exceed " + MAX_MARKS);
        }
        return scaled;
    }

    private static String validateRequiredText(String raw, String fieldName, int maxLength) {
        if (raw == null || raw.isBlank()) {
            throw new BusinessException(ErrorCode.QUESTION_VALIDATION_FAILED, fieldName + " must not be blank");
        }
        String trimmed = raw.trim();
        if (trimmed.length() > maxLength) {
            throw new BusinessException(
                    ErrorCode.QUESTION_VALIDATION_FAILED,
                    fieldName + " must not exceed " + maxLength + " characters");
        }
        return trimmed;
    }

    private static String validateOptionalText(String raw, String fieldName, int maxLength) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.length() > maxLength) {
            throw new BusinessException(
                    ErrorCode.QUESTION_VALIDATION_FAILED,
                    fieldName + " must not exceed " + maxLength + " characters");
        }
        return trimmed;
    }

    private static String validateOptionalImageKey(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.length() > MAX_IMAGE_KEY_LENGTH) {
            throw new BusinessException(
                    ErrorCode.QUESTION_VALIDATION_FAILED,
                    "Image key must not exceed " + MAX_IMAGE_KEY_LENGTH + " characters");
        }
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (trimmed.contains("..") || lower.startsWith("javascript:") || lower.startsWith("data:")) {
            throw new BusinessException(
                    ErrorCode.QUESTION_VALIDATION_FAILED,
                    "Image key contains disallowed path or URI scheme");
        }
        return trimmed;
    }

    private static List<String> validateAndNormalizeTags(List<String> rawTags) {
        if (rawTags == null || rawTags.isEmpty()) {
            return List.of();
        }
        Set<String> normalized = new LinkedHashSet<>();
        for (String raw : rawTags) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            String clean = raw.trim().toLowerCase(Locale.ROOT);
            if (clean.length() > MAX_TAG_LENGTH) {
                throw new BusinessException(
                        ErrorCode.QUESTION_VALIDATION_FAILED,
                        "Each tag must not exceed " + MAX_TAG_LENGTH + " characters");
            }
            normalized.add(clean);
            if (normalized.size() > MAX_TAGS) {
                throw new BusinessException(
                        ErrorCode.QUESTION_VALIDATION_FAILED,
                        "A question cannot have more than " + MAX_TAGS + " tags");
            }
        }
        return new ArrayList<>(normalized);
    }

    @Override
    public String toString() {
        return "Question{id=" + getId()
                + ", teacherId=" + teacherId
                + ", type=" + type
                + ", marks=" + marks
                + ", difficulty=" + difficulty
                + ", status=" + status
                + ", version=" + getVersion()
                + ", optionCount=" + options.size()
                + '}';
    }
}
