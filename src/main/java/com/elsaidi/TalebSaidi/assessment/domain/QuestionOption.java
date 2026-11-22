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
 * Answer choice belonging to an objective Question Bank item ({@code MCQ_SINGLE}, {@code MCQ_MULTI},
 * or {@code TRUE_FALSE}) mapped to {@code question_options} (V004__assessment.sql, ASM-001).
 *
 * <p><strong>Security invariant:</strong> {@link #correct} is strictly server-side authoring/grading metadata
 * and is redacted in {@link #toString()} so answer keys never leak into application logs.</p>
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "question_options")
public class QuestionOption {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false, updatable = false)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "question_id", nullable = false, updatable = false)
    private Question question;

    @Column(name = "text", nullable = false, columnDefinition = "TEXT")
    private String text;

    @Column(name = "is_correct", nullable = false)
    private boolean correct;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    QuestionOption(Question question, String text, boolean correct, int sortOrder) {
        this.question = Objects.requireNonNull(question, "question must not be null");
        this.text = Objects.requireNonNull(text, "option text must not be null");
        this.correct = correct;
        this.sortOrder = sortOrder;
    }

    @Override
    public String toString() {
        return "QuestionOption{id=" + id + ", sortOrder=" + sortOrder + ", correct=[REDACTED]}";
    }
}
