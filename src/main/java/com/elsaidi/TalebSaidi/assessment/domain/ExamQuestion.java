package com.elsaidi.TalebSaidi.assessment.domain;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Frozen, immutable snapshot of an assessment question mapped to {@code exam_questions}
 * (V004__assessment.sql, V006, BR-07, ASM-005, ASM-006).
 *
 * <p><strong>Copy-on-Add Architecture (BR-07):</strong>
 * Copies all question data and option choices from the question bank at assembly time.
 * {@link #sourceQuestionId} has NO foreign key constraint intentionally, ensuring that subsequent
 * modifications, soft-deletion, or archiving of the source question bank item NEVER alter
 * or invalidate this snapshot.</p>
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "exam_questions")
public class ExamQuestion {

    public static final BigDecimal MAX_MARKS = new BigDecimal("9999.99");

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false, updatable = false)
    private Long id;

    @Column(name = "exam_id", nullable = false, updatable = false)
    private UUID examId;

    @Column(name = "source_question_id")
    private UUID sourceQuestionId;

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

    @Column(name = "sort_order", nullable = false)
    private int sortOrder = 0;

    @OneToMany(mappedBy = "examQuestion", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    @OrderBy("sortOrder ASC")
    private List<ExamQuestionOption> options = new ArrayList<>();

    private ExamQuestion(
            UUID examId,
            UUID sourceQuestionId,
            QuestionType type,
            String text,
            String imageKey,
            BigDecimal marks,
            String explanation,
            int sortOrder) {
        this.examId = Objects.requireNonNull(examId, "examId must not be null");
        this.sourceQuestionId = sourceQuestionId;
        this.type = Objects.requireNonNull(type, "type must not be null");
        this.text = validateText(text);
        this.imageKey = imageKey;
        this.marks = validateMarks(marks);
        this.explanation = explanation;
        this.sortOrder = Math.max(0, sortOrder);
    }

    /**
     * Creates a Copy-on-Add frozen question snapshot from a source Question Bank item (BR-07, ASM-005).
     */
    public static ExamQuestion fromQuestion(
            UUID examId,
            Question source,
            BigDecimal overrideMarks,
            int sortOrder) {
        Objects.requireNonNull(source, "source Question must not be null");
        BigDecimal effectiveMarks = overrideMarks != null ? overrideMarks : source.getMarks();

        ExamQuestion eq = new ExamQuestion(
                examId,
                source.getId(),
                source.getType(),
                source.getText(),
                source.getImageKey(),
                effectiveMarks,
                source.getExplanation(),
                sortOrder
        );

        if (source.getOptions() != null) {
            for (QuestionOption opt : source.getOptions()) {
                eq.options.add(new ExamQuestionOption(eq, opt.getText(), opt.isCorrect(), opt.getSortOrder()));
            }
        }
        return eq;
    }

    /**
     * Updates question marks or sort order on an editable draft (ASM-005).
     */
    public void update(BigDecimal marks, Integer sortOrder) {
        if (marks != null) {
            this.marks = validateMarks(marks);
        }
        if (sortOrder != null) {
            if (sortOrder < 0) {
                throw new BusinessException(ErrorCode.ASSESSMENT_CONFIG_INVALID, "sortOrder must be >= 0");
            }
            this.sortOrder = sortOrder;
        }
    }

    public void setSortOrder(int sortOrder) {
        if (sortOrder < 0) {
            throw new BusinessException(ErrorCode.ASSESSMENT_CONFIG_INVALID, "sortOrder must be >= 0");
        }
        this.sortOrder = sortOrder;
    }

    public List<ExamQuestionOption> getOptions() {
        return Collections.unmodifiableList(options);
    }

    private static String validateText(String text) {
        if (text == null || text.trim().isEmpty()) {
            throw new BusinessException(ErrorCode.QUESTION_VALIDATION_FAILED, "Question text must not be blank");
        }
        return text.trim();
    }

    private static BigDecimal validateMarks(BigDecimal marks) {
        if (marks == null || marks.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException(ErrorCode.ASSESSMENT_CONFIG_INVALID, "Question marks must be strictly positive");
        }
        if (marks.compareTo(MAX_MARKS) > 0) {
            throw new BusinessException(ErrorCode.ASSESSMENT_CONFIG_INVALID, "Question marks cannot exceed " + MAX_MARKS);
        }
        return marks.setScale(2, RoundingMode.HALF_UP);
    }
}
