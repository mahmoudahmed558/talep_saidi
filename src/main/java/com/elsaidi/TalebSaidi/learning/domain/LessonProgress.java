package com.elsaidi.TalebSaidi.learning.domain;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Single source of truth for a student's progress, resume position, watched time, and completion state
 * in a lesson (LRN-001, D-009, BR-15, V003__enrollment_learning.sql).
 *
 * <p><strong>Key Domain Rules:</strong>
 * <ul>
 *   <li>Uniqueness is enforced by composite PK {@code (student_id, lesson_id)}.</li>
 *   <li>State transitions are derived deterministically:
 *       {@code NOT_STARTED -> IN_PROGRESS -> COMPLETED}; once {@code COMPLETED}, a lesson never regresses
 *       back to {@code IN_PROGRESS} even if the student rewatches from position 0.</li>
 *   <li>Server-side completion rule ({@code D-009 / BR-15}): for video lessons ({@code durationSec > 0}),
 *       completion triggers strictly when {@code watched_sec / duration_sec >= 0.60} (60%); seeking to the end
 *       without accumulating watched seconds does NOT trigger completion.</li>
 * </ul>
 * </p>
 */
@Entity
@Table(name = "lesson_progress")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class LessonProgress {

    public static final int COMPLETION_THRESHOLD_PERCENT = 60;
    public static final int MAX_WATCHED_DELTA_PER_UPDATE_SEC = 600;

    @EmbeddedId
    private LessonProgressId id;

    @Column(name = "last_position_sec", nullable = false)
    private int lastPositionSec = 0;

    @Column(name = "watched_sec", nullable = false)
    private int watchedSec = 0;

    @Column(name = "views_used", nullable = false)
    private int viewsUsed = 0;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    private LessonProgress(UUID studentId, UUID lessonId, Instant now) {
        this.id = LessonProgressId.of(studentId, lessonId);
        this.lastPositionSec = 0;
        this.watchedSec = 0;
        this.viewsUsed = 0;
        this.completedAt = null;
        this.updatedAt = Objects.requireNonNull(now, "now must not be null");
    }

    public static LessonProgress initialize(UUID studentId, UUID lessonId, Instant now) {
        return new LessonProgress(studentId, lessonId, now != null ? now : Instant.now());
    }

    public UUID getStudentId() {
        return id != null ? id.getStudentId() : null;
    }

    public UUID getLessonId() {
        return id != null ? id.getLessonId() : null;
    }

    /**
     * Records student viewing activity, updates resume position, accumulates honest watched seconds,
     * and evaluates the server-side 60% completion rule (D-009, BR-15).
     */
    public void recordActivity(
            int newLastPositionSec,
            int watchedDeltaSec,
            boolean markCompletedIfNoVideo,
            Integer totalDurationSec,
            Instant now) {
        Objects.requireNonNull(now, "now must not be null");
        if (newLastPositionSec < 0) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "lastPositionSec cannot be negative");
        }
        if (watchedDeltaSec < 0 || watchedDeltaSec > MAX_WATCHED_DELTA_PER_UPDATE_SEC) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED,
                    "watchedDeltaSec must be between 0 and " + MAX_WATCHED_DELTA_PER_UPDATE_SEC);
        }

        int effectivePosition = newLastPositionSec;
        if (totalDurationSec != null && totalDurationSec > 0 && effectivePosition > totalDurationSec) {
            effectivePosition = totalDurationSec;
        }
        this.lastPositionSec = effectivePosition;

        if (watchedDeltaSec > 0) {
            long updatedWatched = (long) this.watchedSec + watchedDeltaSec;
            if (totalDurationSec != null && totalDurationSec > 0) {
                updatedWatched = Math.min(updatedWatched, totalDurationSec);
            }
            this.watchedSec = (int) Math.min(Integer.MAX_VALUE, updatedWatched);
        }

        // Server-side completion rule (D-009 / BR-15): >= 60% of video duration, or explicit completion for non-video lessons
        if (this.completedAt == null) {
            if (totalDurationSec != null && totalDurationSec > 0) {
                if ((long) this.watchedSec * 100L >= (long) totalDurationSec * COMPLETION_THRESHOLD_PERCENT) {
                    this.completedAt = now;
                }
            } else if (markCompletedIfNoVideo) {
                this.completedAt = now;
            }
        }

        this.updatedAt = now;
    }

    public void incrementViewsUsed(Instant now) {
        Objects.requireNonNull(now, "now must not be null");
        this.viewsUsed += 1;
        this.updatedAt = now;
    }

    public LessonProgressStatus resolveStatus() {
        if (this.completedAt != null) {
            return LessonProgressStatus.COMPLETED;
        }
        if (this.lastPositionSec > 0 || this.watchedSec > 0 || this.viewsUsed > 0) {
            return LessonProgressStatus.IN_PROGRESS;
        }
        return LessonProgressStatus.NOT_STARTED;
    }

    public int calculateCompletionPercent(Integer totalDurationSec) {
        if (totalDurationSec != null && totalDurationSec > 0) {
            int raw = (int) Math.min(100L, ((long) this.watchedSec * 100L) / totalDurationSec);
            return this.completedAt != null ? Math.max(COMPLETION_THRESHOLD_PERCENT, raw) : raw;
        }
        return this.completedAt != null ? 100 : 0;
    }
}
