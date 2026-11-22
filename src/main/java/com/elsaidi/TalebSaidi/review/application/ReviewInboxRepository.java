package com.elsaidi.TalebSaidi.review.application;

import com.elsaidi.TalebSaidi.review.api.ReviewInboxItemView;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.UUID;

/**
 * Output port for querying items awaiting teacher review in the current teacher space (REV-002).
 */
public interface ReviewInboxRepository {

    Page<ReviewInboxItemView> findPendingReviews(UUID teacherId, String entityType, Pageable pageable);

    long countPendingReviews(UUID teacherId);
}
