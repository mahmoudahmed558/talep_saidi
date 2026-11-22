package com.elsaidi.TalebSaidi.assessment.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Structured student answer row materialized atomically upon attempt submission
 * (V004 {@code attempt_answers}, ASM-012, ASM-013).
 *
 * <p>Protected at the database level by {@code CONSTRAINT ux_answer UNIQUE (attempt_id, exam_question_id)}
 * so a question answer is materialized strictly once per attempt.</p>
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "attempt_answers")
public class AttemptAnswer {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", updatable = false, nullable = false)
    private Long id;

    @Column(name = "attempt_id", nullable = false, updatable = false)
    private UUID attemptId;

    @Column(name = "exam_question_id", nullable = false, updatable = false)
    private Long examQuestionId;

    @Column(name = "selected_option_ids", nullable = false, columnDefinition = "bigint[]")
    private Long[] selectedOptionIds = new Long[0];

    @Column(name = "answer_text", columnDefinition = "TEXT")
    private String answerText;

    @Column(name = "answer_image_key", length = 300)
    private String answerImageKey;

    @Column(name = "is_correct")
    private Boolean correct;

    @Column(name = "score", precision = 6, scale = 2)
    private BigDecimal score;

    @Column(name = "graded_by")
    private UUID gradedBy;

    @Column(name = "graded_at")
    private Instant gradedAt;

    @Column(name = "feedback", columnDefinition = "TEXT")
    private String feedback;

    private AttemptAnswer(
            UUID attemptId,
            Long examQuestionId,
            Long[] selectedOptionIds,
            String answerText,
            String answerImageKey) {
        this.attemptId = Objects.requireNonNull(attemptId, "attemptId must not be null");
        this.examQuestionId = Objects.requireNonNull(examQuestionId, "examQuestionId must not be null");
        this.selectedOptionIds = selectedOptionIds != null ? selectedOptionIds.clone() : new Long[0];
        this.answerText = answerText;
        this.answerImageKey = answerImageKey;
    }

    public static AttemptAnswer capture(
            UUID attemptId,
            Long examQuestionId,
            Long[] selectedOptionIds,
            String answerText,
            String answerImageKey) {
        return new AttemptAnswer(attemptId, examQuestionId, selectedOptionIds, answerText, answerImageKey);
    }

    public List<Long> getSelectedOptionIdList() {
        return selectedOptionIds == null ? List.of() : Arrays.asList(selectedOptionIds);
    }

    public boolean hasResponse() {
        boolean hasOptions = selectedOptionIds != null && selectedOptionIds.length > 0;
        boolean hasText = answerText != null && !answerText.isBlank();
        boolean hasImage = answerImageKey != null && !answerImageKey.isBlank();
        return hasOptions || hasText || hasImage;
    }

    public void markAutoGraded(Boolean isCorrect, BigDecimal score, Instant gradedAt) {
        this.correct = isCorrect;
        this.score = score != null ? score.setScale(2, RoundingMode.HALF_UP) : null;
        this.gradedAt = gradedAt;
    }

    @Override
    public String toString() {
        return "AttemptAnswer{id=" + id
                + ", attemptId=" + attemptId
                + ", examQuestionId=" + examQuestionId
                + ", selectedOptionsCount=" + (selectedOptionIds != null ? selectedOptionIds.length : 0)
                + ", hasText=" + (answerText != null && !answerText.isBlank())
                + ", score=" + score
                + '}';
    }
}
