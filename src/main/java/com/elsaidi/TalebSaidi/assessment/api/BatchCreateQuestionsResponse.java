package com.elsaidi.TalebSaidi.assessment.api;

import java.util.List;

/**
 * Response payload for atomic idempotent bulk creation of Question Bank items (Wave 06 — ISS-06).
 */
public record BatchCreateQuestionsResponse(
        boolean idempotentReplay,
        String idempotencyKey,
        QuestionGroupView group,
        List<QuestionView> questions
) {
}
