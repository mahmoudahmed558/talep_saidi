package com.elsaidi.TalebSaidi.catalog.application;

import java.util.UUID;

/**
 * Public cross-module DTO representing lesson ownership and publication visibility
 * for decoupled modules such as {@code assessment} (ASM-003, ASM-004).
 */
public record LessonOwnershipSummaryDto(
        UUID lessonId,
        UUID courseId,
        UUID teacherId,
        String title,
        boolean published,
        boolean archived,
        boolean freePreview
) {
}
