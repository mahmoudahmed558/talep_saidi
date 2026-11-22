package com.elsaidi.TalebSaidi.learning.api;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import java.time.Instant;

/**
 * Periodic playback heartbeat payload sent by the student client player (MED-006, ص 69-73).
 * Enforces positive position, bounded watched delta (<= 60s per heartbeat to prevent cheat/skip),
 * and session start flag to count views against max_views ceiling (BR-15).
 */
public record LessonHeartbeatRequest(
        @Min(value = 0, message = "positionSec cannot be negative")
        int positionSec,

        @Min(value = 0, message = "deltaSec cannot be negative")
        @Max(value = 60, message = "deltaSec cannot exceed 60 seconds per heartbeat")
        int deltaSec,

        Boolean startSession,
        Instant clientTimestamp
) {
}
