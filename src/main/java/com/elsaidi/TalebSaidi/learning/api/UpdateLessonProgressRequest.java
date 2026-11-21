package com.elsaidi.TalebSaidi.learning.api;

import com.elsaidi.TalebSaidi.learning.domain.LessonProgress;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * Request payload to update a student's resume position and watched time for a lesson (LRN-001, D-009).
 */
public record UpdateLessonProgressRequest(
        @NotNull(message = "lastPositionSec is required")
        @Min(value = 0, message = "lastPositionSec cannot be negative")
        Integer lastPositionSec,

        @NotNull(message = "watchedDeltaSec is required")
        @Min(value = 0, message = "watchedDeltaSec cannot be negative")
        @Max(value = LessonProgress.MAX_WATCHED_DELTA_PER_UPDATE_SEC,
                message = "watchedDeltaSec cannot exceed 600 seconds per update")
        Integer watchedDeltaSec,

        Boolean markCompleted
) {
    public UpdateLessonProgressRequest(Integer lastPositionSec, Integer watchedDeltaSec) {
        this(lastPositionSec, watchedDeltaSec, false);
    }
}
