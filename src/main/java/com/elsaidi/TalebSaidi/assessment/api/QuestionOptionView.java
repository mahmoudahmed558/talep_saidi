package com.elsaidi.TalebSaidi.assessment.api;

/**
 * Authoring-only view of a Question Bank option (strictly restricted to TEACHER / authorized MODERATOR).
 * NEVER exposed to students.
 */
public record QuestionOptionView(
        Long id,
        String text,
        boolean correct,
        int sortOrder
) {
    @Override
    public String toString() {
        return "QuestionOptionView{id=" + id + ", sortOrder=" + sortOrder + ", correct=[REDACTED]}";
    }
}
