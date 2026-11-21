package com.elsaidi.TalebSaidi.learning.domain;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("LessonProgress Domain State Machine & 60% Completion Rule Tests (LRN-001, D-009)")
class LessonProgressDomainTest {

    private static final Instant T0 = Instant.parse("2026-11-21T10:00:00Z");

    @Test
    @DisplayName("Initial state is NOT_STARTED; partial viewing moves to IN_PROGRESS; seeking without watching does NOT complete")
    void antiSkipAndPartialProgress() {
        LessonProgress p = LessonProgress.initialize(UUID.randomUUID(), UUID.randomUUID(), T0);
        assertThat(p.resolveStatus()).isEqualTo(LessonProgressStatus.NOT_STARTED);
        assertThat(p.calculateCompletionPercent(1000)).isEqualTo(0);

        // Seeking straight to 990s with only 10s actually watched stays IN_PROGRESS (1%)
        p.recordActivity(990, 10, false, 1000, T0.plusSeconds(10));
        assertThat(p.resolveStatus()).isEqualTo(LessonProgressStatus.IN_PROGRESS);
        assertThat(p.getLastPositionSec()).isEqualTo(990);
        assertThat(p.getWatchedSec()).isEqualTo(10);
        assertThat(p.calculateCompletionPercent(1000)).isEqualTo(1);
        assertThat(p.getCompletedAt()).isNull();
    }

    @Test
    @DisplayName("Exact 60% boundary triggers COMPLETED (D-009) and never regresses even if rewatched from position 0")
    void sixtyPercentBoundaryAndNoRegression() {
        LessonProgress p = LessonProgress.initialize(UUID.randomUUID(), UUID.randomUUID(), T0);

        // 599 / 1000 = 59% -> still IN_PROGRESS
        p.recordActivity(599, 599, false, 1000, T0.plusSeconds(600));
        assertThat(p.resolveStatus()).isEqualTo(LessonProgressStatus.IN_PROGRESS);
        assertThat(p.calculateCompletionPercent(1000)).isEqualTo(59);
        assertThat(p.getCompletedAt()).isNull();

        // +1s -> 600 / 1000 = 60% -> COMPLETED!
        Instant completedAt = T0.plusSeconds(601);
        p.recordActivity(600, 1, false, 1000, completedAt);
        assertThat(p.resolveStatus()).isEqualTo(LessonProgressStatus.COMPLETED);
        assertThat(p.calculateCompletionPercent(1000)).isEqualTo(60);
        assertThat(p.getCompletedAt()).isEqualTo(completedAt);

        // Rewatching from position 0 keeps COMPLETED & original completedAt while updating resume position
        Instant rewatchAt = T0.plusSeconds(900);
        p.recordActivity(0, 30, false, 1000, rewatchAt);
        assertThat(p.resolveStatus()).isEqualTo(LessonProgressStatus.COMPLETED);
        assertThat(p.getLastPositionSec()).isEqualTo(0);
        assertThat(p.getWatchedSec()).isEqualTo(630);
        assertThat(p.getCompletedAt()).isEqualTo(completedAt);
        assertThat(p.getUpdatedAt()).isEqualTo(rewatchAt);
    }

    @Test
    @DisplayName("Non-video lesson completes cleanly when markCompleted=true; invalid inputs rejected")
    void nonVideoCompletionAndValidation() {
        LessonProgress p = LessonProgress.initialize(UUID.randomUUID(), UUID.randomUUID(), T0);
        p.recordActivity(0, 0, true, null, T0.plusSeconds(5));
        assertThat(p.resolveStatus()).isEqualTo(LessonProgressStatus.COMPLETED);
        assertThat(p.calculateCompletionPercent(null)).isEqualTo(100);

        assertThatThrownBy(() -> p.recordActivity(-1, 10, false, 1000, T0))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        assertThatThrownBy(() -> p.recordActivity(100, 601, false, 1000, T0))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }
}
