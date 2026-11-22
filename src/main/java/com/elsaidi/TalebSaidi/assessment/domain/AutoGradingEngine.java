package com.elsaidi.TalebSaidi.assessment.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Pure domain service implementing automated scoring for assessment submissions (ASM-013).
 *
 * <p><strong>Invariants & Policies:</strong>
 * <ul>
 *   <li><strong>MCQ_SINGLE / TRUE_FALSE:</strong> Awards full question marks if and only if the student selected
 *       the single exact correct option. Any extra selection, wrong selection, or empty selection receives 0.00.</li>
 *   <li><strong>MCQ_MULTI:</strong> Awards full question marks if and only if the normalized student selected
 *       options set exactly matches the set of all correct options ({@link ScoringMode#EXACT_MULTI_MATCH}).
 *       Empty, partial, or excessive selections receive 0.00. Input arrays are normalized (nulls/duplicates removed).</li>
 *   <li><strong>ESSAY:</strong> Excluded from automated grading ({@code isCorrect = null, score = null}).
 *       Triggers attempt status {@link ExamAttemptStatus#PENDING_MANUAL} and sets {@code finalScore = null}
 *       until manual teacher grading in Phase 10 (GRD).</li>
 *   <li><strong>Pure Auto-Graded Exam:</strong> If no essay questions exist, the attempt is immediately finalized
 *       with {@link ExamAttemptStatus#GRADED} and {@code finalScore = autoScore}.</li>
 * </ul>
 * </p>
 */
public final class AutoGradingEngine {

    public static final BigDecimal ZERO_SCORE = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

    private AutoGradingEngine() {}

    public record QuestionGradeResult(
            Long examQuestionId,
            QuestionType questionType,
            boolean autoGraded,
            Boolean isCorrect,
            BigDecimal score,
            Instant gradedAt
    ) {}

    public record AttemptGradeSummary(
            BigDecimal autoScore,
            BigDecimal finalScore,
            ExamAttemptStatus targetStatus,
            boolean hasEssay,
            Map<Long, QuestionGradeResult> questionGrades
    ) {}

    /**
     * Grades a single question against student selected option IDs or essay submission.
     */
    public static QuestionGradeResult gradeQuestion(
            ExamQuestion question,
            Long[] rawSelectedOptionIds,
            Instant gradedAt) {
        Objects.requireNonNull(question, "question must not be null");
        QuestionType type = question.getType();

        if (type == QuestionType.ESSAY) {
            return new QuestionGradeResult(
                    question.getId(),
                    type,
                    false,
                    null,
                    null,
                    null
            );
        }

        BigDecimal maxMarks = question.getMarks().setScale(2, RoundingMode.HALF_UP);
        Set<Long> correctOptionIds = extractCorrectOptionIds(question);
        Set<Long> studentOptionIds = normalizeSelectedOptions(rawSelectedOptionIds);

        boolean isCorrect = switch (type) {
            case MCQ_SINGLE, TRUE_FALSE -> {
                // Must have exactly one correct option and student must choose exactly that option
                if (studentOptionIds.size() != 1 || correctOptionIds.size() != 1) {
                    yield false;
                }
                yield studentOptionIds.equals(correctOptionIds);
            }
            case MCQ_MULTI -> {
                // Exact set match: student must have chosen at least one option and exactly all correct options
                if (studentOptionIds.isEmpty() || correctOptionIds.isEmpty()) {
                    yield false;
                }
                yield studentOptionIds.equals(correctOptionIds);
            }
            default -> false;
        };

        BigDecimal awardedScore = isCorrect ? maxMarks : ZERO_SCORE;

        return new QuestionGradeResult(
                question.getId(),
                type,
                true,
                isCorrect,
                awardedScore,
                gradedAt
        );
    }

    /**
     * Grades all frozen questions for an attempt given the student's final draft answers map.
     */
    public static AttemptGradeSummary gradeAttempt(
            List<ExamQuestion> frozenQuestions,
            Map<String, Object> finalDraft,
            Instant gradedAt) {
        Objects.requireNonNull(frozenQuestions, "frozenQuestions must not be null");
        Map<String, Object> safeDraft = finalDraft != null ? finalDraft : Collections.emptyMap();

        Map<Long, QuestionGradeResult> grades = new LinkedHashMap<>();
        BigDecimal autoScoreAccumulator = ZERO_SCORE;
        boolean hasEssay = false;

        for (ExamQuestion q : frozenQuestions) {
            if (q.getType() == QuestionType.ESSAY) {
                hasEssay = true;
            }
            AttemptDraftCodec.ExtractedAnswer extracted = AttemptDraftCodec.extractAnswer(q, safeDraft);
            QuestionGradeResult result = gradeQuestion(q, extracted.selectedOptionIds(), gradedAt);
            grades.put(q.getId(), result);

            if (result.autoGraded() && result.score() != null) {
                autoScoreAccumulator = autoScoreAccumulator.add(result.score());
            }
        }

        BigDecimal scaledAutoScore = autoScoreAccumulator.setScale(2, RoundingMode.HALF_UP);
        ExamAttemptStatus targetStatus = hasEssay ? ExamAttemptStatus.PENDING_MANUAL : ExamAttemptStatus.GRADED;
        BigDecimal finalScore = hasEssay ? null : scaledAutoScore;

        return new AttemptGradeSummary(
                scaledAutoScore,
                finalScore,
                targetStatus,
                hasEssay,
                Collections.unmodifiableMap(grades)
        );
    }

    private static Set<Long> extractCorrectOptionIds(ExamQuestion question) {
        if (question.getOptions() == null) {
            return Collections.emptySet();
        }
        Set<Long> set = new LinkedHashSet<>();
        for (ExamQuestionOption opt : question.getOptions()) {
            if (opt.isCorrect()) {
                set.add(opt.getId());
            }
        }
        return set;
    }

    private static Set<Long> normalizeSelectedOptions(Long[] raw) {
        if (raw == null || raw.length == 0) {
            return Collections.emptySet();
        }
        Set<Long> set = new LinkedHashSet<>();
        for (Long id : raw) {
            if (id != null) {
                set.add(id);
            }
        }
        return set;
    }
}
