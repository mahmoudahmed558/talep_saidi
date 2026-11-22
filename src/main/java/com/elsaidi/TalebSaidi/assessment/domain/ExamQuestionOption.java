package com.elsaidi.TalebSaidi.assessment.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.Objects;

/**
 * Immutable/frozen answer option choice mapped to {@code exam_question_options} (V004, V006, BR-07, ASM-005, ASM-006).
 *
 * <p><strong>Security invariant:</strong> {@link #correct} is strictly server-side grading metadata
 * and is redacted in {@link #toString()} so answer keys never leak into application logs.</p>
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "exam_question_options")
public class ExamQuestionOption {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false, updatable = false)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "exam_question_id", nullable = false, updatable = false)
    private ExamQuestion examQuestion;

    @Column(name = "text", nullable = false, columnDefinition = "TEXT")
    private String text;

    @Column(name = "is_correct", nullable = false)
    private boolean correct;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    public ExamQuestionOption(ExamQuestion examQuestion, String text, boolean correct, int sortOrder) {
        this.examQuestion = Objects.requireNonNull(examQuestion, "examQuestion must not be null");
        this.text = validateOptionText(text);
        this.correct = correct;
        this.sortOrder = sortOrder;
    }

    private static String validateOptionText(String text) {
        if (text == null || text.trim().isEmpty()) {
            throw new IllegalArgumentException("Option text must not be blank");
        }
        return text.trim();
    }

    @Override
    public String toString() {
        return "ExamQuestionOption{id=" + id + ", sortOrder=" + sortOrder + ", correct=[REDACTED]}";
    }
}
