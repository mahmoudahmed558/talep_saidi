package com.elsaidi.TalebSaidi.review.application;

import com.elsaidi.TalebSaidi.review.api.ContentReviewHistoryEntryView;

import java.util.List;
import java.util.UUID;

/**
 * Output port for querying chronological content review history and asserting teacher tenant ownership (REV-003).
 */
public interface ReviewHistoryRepository {

    List<ContentReviewHistoryEntryView> findHistory(String entityType, UUID entityId);

    boolean verifyEntityOwnership(UUID teacherId, String entityType, UUID entityId);
}
