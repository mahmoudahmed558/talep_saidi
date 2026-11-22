package com.elsaidi.TalebSaidi.review.application;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.security.TeacherScope;
import com.elsaidi.TalebSaidi.common.security.TenantDatabaseSessionHelper;
import com.elsaidi.TalebSaidi.review.api.ContentReviewHistoryEntryView;
import com.elsaidi.TalebSaidi.review.api.ReviewInboxItemView;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * Application service for Teacher Review Inbox and chronological review audit history (REV-001, REV-002, REV-003).
 * Strictly enforces teacher space multi-tenant isolation and Anti-IDOR protections.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TeacherReviewService {

    private final ReviewInboxRepository reviewInboxRepository;
    private final ReviewHistoryRepository reviewHistoryRepository;
    private final TeacherScope teacherScope;
    private final TenantDatabaseSessionHelper tenantDatabaseSessionHelper;

    public Page<ReviewInboxItemView> getReviewInbox(String entityType, Pageable pageable) {
        UUID teacherId = teacherScope.requireEffectiveTeacherId();
        tenantDatabaseSessionHelper.bindTransactionTenant(teacherId);
        return reviewInboxRepository.findPendingReviews(teacherId, entityType, pageable);
    }

    public long getPendingCount() {
        UUID teacherId = teacherScope.requireEffectiveTeacherId();
        tenantDatabaseSessionHelper.bindTransactionTenant(teacherId);
        return reviewInboxRepository.countPendingReviews(teacherId);
    }

    public List<ContentReviewHistoryEntryView> getReviewHistory(String entityType, UUID entityId) {
        UUID teacherId = teacherScope.requireEffectiveTeacherId();
        tenantDatabaseSessionHelper.bindTransactionTenant(teacherId);

        if (entityType == null || entityType.isBlank()) {
            throw new BusinessException(ErrorCode.UNSUPPORTED_REVIEW_ENTITY_TYPE, "entityType is required");
        }

        boolean owned = reviewHistoryRepository.verifyEntityOwnership(teacherId, entityType, entityId);
        if (!owned) {
            throw new BusinessException(
                    ErrorCode.REVIEW_ENTITY_NOT_FOUND,
                    "Content entity " + entityType + " (" + entityId + ") not found or access denied in this teacher space"
            );
        }

        return reviewHistoryRepository.findHistory(entityType, entityId);
    }
}
