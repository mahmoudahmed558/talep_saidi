package com.elsaidi.TalebSaidi.grading.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Structured response after adjusting an essay answer score (GRD-004, BR-12).
 *
 * <p>Preserves previous score, newly awarded score, calculated delta, mandatory audit reason,
 * and the recomputed authoritative attempt scores.</p>
 */
public record AdjustScoreResponse(
        UUID attemptId,
        UUID examId,
        Long examQuestionId,
        BigDecimal previousScore,
        BigDecimal newScore,
        BigDecimal scoreDelta,
        BigDecimal maxMarks,
        Boolean isCorrect,
        String reason,
        String feedback,
        UUID adjustedBy,
        Instant adjustedAt,
        String attemptStatus,
        BigDecimal autoScore,
        BigDecimal autoMaxScore,
        BigDecimal manualScore,
        BigDecimal manualMaxScore,
        BigDecimal finalScore,
        BigDecimal maxScore,
        BigDecimal percentage,
        long scoreVersion
) {}
