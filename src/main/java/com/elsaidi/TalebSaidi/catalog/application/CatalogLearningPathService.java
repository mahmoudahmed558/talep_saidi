package com.elsaidi.TalebSaidi.catalog.application;

import com.elsaidi.TalebSaidi.catalog.api.AddCourseToPathRequest;
import com.elsaidi.TalebSaidi.catalog.api.ContentWorkflowActionRequest;
import com.elsaidi.TalebSaidi.catalog.api.CreateLearningPathRequest;
import com.elsaidi.TalebSaidi.catalog.api.LearningPathCourseItemView;
import com.elsaidi.TalebSaidi.catalog.api.ReorderLearningPathCoursesRequest;
import com.elsaidi.TalebSaidi.catalog.api.SetLearningPathCoursesRequest;
import com.elsaidi.TalebSaidi.catalog.api.TeacherLearningPathView;
import com.elsaidi.TalebSaidi.catalog.api.UpdateLearningPathRequest;
import com.elsaidi.TalebSaidi.catalog.domain.ContentTransitionResult;
import com.elsaidi.TalebSaidi.catalog.domain.Course;
import com.elsaidi.TalebSaidi.catalog.domain.CourseStatus;
import com.elsaidi.TalebSaidi.catalog.domain.LearningPath;
import com.elsaidi.TalebSaidi.catalog.domain.LearningPathCourse;
import com.elsaidi.TalebSaidi.catalog.infrastructure.CourseRepository;
import com.elsaidi.TalebSaidi.catalog.infrastructure.LearningPathCourseRepository;
import com.elsaidi.TalebSaidi.catalog.infrastructure.LearningPathRepository;
import com.elsaidi.TalebSaidi.common.audit.AuditTrailPublisher;
import com.elsaidi.TalebSaidi.common.audit.ContentReviewTrailPublisher;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.common.security.StaffPermission;
import com.elsaidi.TalebSaidi.common.security.TeacherScope;
import com.elsaidi.TalebSaidi.common.security.TenantDatabaseSessionHelper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Teacher-scoped application service managing Learning Paths and sequenced course curriculum (CAT-004, BR-13).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CatalogLearningPathService {

    private static final int MAX_PAGE_SIZE = 100;

    private final LearningPathRepository learningPathRepository;
    private final LearningPathCourseRepository learningPathCourseRepository;
    private final CourseRepository courseRepository;
    private final TeacherScope teacherScope;
    private final TenantDatabaseSessionHelper tenantDbSessionHelper;
    private final AuditTrailPublisher auditTrailPublisher;
    private final ContentReviewTrailPublisher contentReviewTrailPublisher;

    @Transactional
    public TeacherLearningPathView createLearningPath(CreateLearningPathRequest request) {
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.CONTENT_WRITE);
        UUID actorUserId = teacherScope.currentAuthenticatedUser()
                .map(AuthenticatedUser::userId)
                .orElse(effectiveTeacherId);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        LearningPath path = LearningPath.createDraft(
                effectiveTeacherId,
                actorUserId,
                request.title(),
                request.description()
        );

        LearningPath saved = learningPathRepository.saveAndFlush(path);
        auditTrailPublisher.publish(
                "LEARNING_PATH_CREATED",
                "LEARNING_PATH",
                saved.getId().toString(),
                Map.of("teacherId", effectiveTeacherId.toString(), "title", saved.getTitle())
        );

        log.info("Created learning path {} for teacher {}", saved.getId(), effectiveTeacherId);
        return toTeacherView(saved, List.of());
    }

    @Transactional(readOnly = true)
    public Page<TeacherLearningPathView> listMyLearningPaths(CourseStatus status, int page, int size) {
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.CONTENT_WRITE);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        int boundedSize = Math.max(1, Math.min(size, MAX_PAGE_SIZE));
        int boundedPage = Math.max(0, page);
        Pageable pageable = PageRequest.of(boundedPage, boundedSize, org.springframework.data.domain.Sort.by(org.springframework.data.domain.Sort.Direction.DESC, "createdAt"));

        return learningPathRepository.findScopedPaths(effectiveTeacherId, status, pageable)
                .map(path -> toTeacherView(path, loadCourseItemViews(path.getId())));
    }

    @Transactional(readOnly = true)
    public TeacherLearningPathView getLearningPath(UUID pathId) {
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.CONTENT_WRITE);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        LearningPath path = learningPathRepository.findByIdAndTeacherId(pathId, effectiveTeacherId)
                .orElseThrow(() -> new BusinessException(ErrorCode.LEARNING_PATH_NOT_FOUND));

        return toTeacherView(path, loadCourseItemViews(pathId));
    }

    @Transactional
    public TeacherLearningPathView updateLearningPath(UUID pathId, UpdateLearningPathRequest request) {
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.CONTENT_WRITE);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        LearningPath path = learningPathRepository.findByIdAndTeacherIdForUpdate(pathId, effectiveTeacherId)
                .orElseThrow(() -> new BusinessException(ErrorCode.LEARNING_PATH_NOT_FOUND));

        if (!Objects.equals(path.getVersion(), request.version())) {
            throw new BusinessException(
                    ErrorCode.CONCURRENCY_CONFLICT,
                    "Learning path has been modified concurrently. Expected version " + request.version() + " but found " + path.getVersion()
            );
        }

        path.updateDetails(request.title(), request.description());
        LearningPath saved = learningPathRepository.saveAndFlush(path);

        auditTrailPublisher.publish(
                "LEARNING_PATH_UPDATED",
                "LEARNING_PATH",
                saved.getId().toString(),
                Map.of("teacherId", effectiveTeacherId.toString(), "title", saved.getTitle())
        );

        return toTeacherView(saved, loadCourseItemViews(pathId));
    }

    /**
     * Replaces and orders the courses in a learning path (CAT-004: "تحقق من ملكية كل كورس").
     */
    @Transactional
    public TeacherLearningPathView setPathCourses(UUID pathId, SetLearningPathCoursesRequest request) {
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.CONTENT_WRITE);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        LearningPath path = learningPathRepository.findByIdAndTeacherIdForUpdate(pathId, effectiveTeacherId)
                .orElseThrow(() -> new BusinessException(ErrorCode.LEARNING_PATH_NOT_FOUND));

        List<UUID> courseIds = request.courseIds();
        if (courseIds == null) {
            courseIds = List.of();
        }

        // Validate duplicates
        Set<UUID> distinctIds = new HashSet<>(courseIds);
        if (distinctIds.size() != courseIds.size()) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED,
                    "Course IDs list in learning path must not contain duplicates"
            );
        }

        // Validate course ownership: EVERY course must belong to the effective teacher
        for (UUID courseId : courseIds) {
            Course course = courseRepository.findByIdAndTeacherId(courseId, effectiveTeacherId)
                    .orElseThrow(() -> new BusinessException(
                            ErrorCode.LEARNING_PATH_COURSE_INVALID,
                            "Course " + courseId + " does not belong to this teacher or was not found"
                    ));
        }

        learningPathCourseRepository.deleteAllByPathId(pathId);
        learningPathCourseRepository.flush();

        List<LearningPathCourse> newItems = new ArrayList<>();
        for (int i = 0; i < courseIds.size(); i++) {
            newItems.add(learningPathCourseRepository.save(LearningPathCourse.create(pathId, courseIds.get(i), i)));
        }
        learningPathCourseRepository.flush();

        auditTrailPublisher.publish(
                "LEARNING_PATH_COURSES_SET",
                "LEARNING_PATH",
                path.getId().toString(),
                Map.of("teacherId", effectiveTeacherId.toString(), "coursesCount", newItems.size())
        );

        log.info("Set {} courses for learning path {} under teacher {}", newItems.size(), pathId, effectiveTeacherId);
        return toTeacherView(path, loadCourseItemViews(pathId));
    }

    /**
     * Atomically reorders existing courses in a learning path (CAT-004).
     */
    @Transactional
    public TeacherLearningPathView reorderPathCourses(UUID pathId, ReorderLearningPathCoursesRequest request) {
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.CONTENT_WRITE);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        LearningPath path = learningPathRepository.findByIdAndTeacherIdForUpdate(pathId, effectiveTeacherId)
                .orElseThrow(() -> new BusinessException(ErrorCode.LEARNING_PATH_NOT_FOUND));

        List<LearningPathCourse> currentItems = learningPathCourseRepository.findAllByPathIdOrderBySortOrderAsc(pathId);
        Set<UUID> currentCourseIds = currentItems.stream()
                .map(LearningPathCourse::getCourseId)
                .collect(Collectors.toSet());

        List<UUID> requestedOrder = request.orderedCourseIds();
        if (requestedOrder.size() != currentCourseIds.size() || !currentCourseIds.containsAll(requestedOrder)) {
            throw new BusinessException(
                    ErrorCode.LEARNING_PATH_REORDER_INVALID,
                    "Reorder list must contain the exact set of courses currently assigned to this learning path"
            );
        }

        // Re-index atomically using temporary offset to prevent constraint collisions before deferred commit
        int offset = 10000;
        Map<UUID, LearningPathCourse> itemMap = currentItems.stream()
                .collect(Collectors.toMap(LearningPathCourse::getCourseId, Function.identity()));

        for (int i = 0; i < requestedOrder.size(); i++) {
            itemMap.get(requestedOrder.get(i)).updateSortOrder(offset + i);
        }
        learningPathCourseRepository.saveAllAndFlush(currentItems);

        for (int i = 0; i < requestedOrder.size(); i++) {
            itemMap.get(requestedOrder.get(i)).updateSortOrder(i);
        }
        learningPathCourseRepository.saveAllAndFlush(currentItems);

        auditTrailPublisher.publish(
                "LEARNING_PATH_COURSES_REORDERED",
                "LEARNING_PATH",
                path.getId().toString(),
                Map.of("teacherId", effectiveTeacherId.toString(), "coursesCount", requestedOrder.size())
        );

        return toTeacherView(path, loadCourseItemViews(pathId));
    }

    @Transactional
    public TeacherLearningPathView addCourseToPath(UUID pathId, AddCourseToPathRequest request) {
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.CONTENT_WRITE);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        LearningPath path = learningPathRepository.findByIdAndTeacherIdForUpdate(pathId, effectiveTeacherId)
                .orElseThrow(() -> new BusinessException(ErrorCode.LEARNING_PATH_NOT_FOUND));

        UUID courseId = request.courseId();
        // Verify ownership (CAT-004)
        courseRepository.findByIdAndTeacherId(courseId, effectiveTeacherId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.LEARNING_PATH_COURSE_INVALID,
                        "Course " + courseId + " does not belong to this teacher or was not found"
                ));

        if (learningPathCourseRepository.existsByIdPathIdAndIdCourseId(pathId, courseId)) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED,
                    "Course is already part of this learning path"
            );
        }

        int nextOrder = learningPathCourseRepository.countByIdPathId(pathId);
        learningPathCourseRepository.saveAndFlush(LearningPathCourse.create(pathId, courseId, nextOrder));

        return toTeacherView(path, loadCourseItemViews(pathId));
    }

    @Transactional
    public TeacherLearningPathView removeCourseFromPath(UUID pathId, UUID courseId) {
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.CONTENT_WRITE);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        LearningPath path = learningPathRepository.findByIdAndTeacherIdForUpdate(pathId, effectiveTeacherId)
                .orElseThrow(() -> new BusinessException(ErrorCode.LEARNING_PATH_NOT_FOUND));

        learningPathCourseRepository.deleteByPathIdAndCourseId(pathId, courseId);
        learningPathCourseRepository.flush();

        // Compact remaining courses
        List<LearningPathCourse> remaining = learningPathCourseRepository.findAllByPathIdOrderBySortOrderAsc(pathId);
        for (int i = 0; i < remaining.size(); i++) {
            remaining.get(i).updateSortOrder(i);
        }
        learningPathCourseRepository.saveAllAndFlush(remaining);

        return toTeacherView(path, loadCourseItemViews(pathId));
    }

    /**
     * Submits a DRAFT or REJECTED learning path for review (TEACHER or MODERATOR with CONTENT_WRITE, CAT-006).
     */
    @Transactional
    public TeacherLearningPathView submitLearningPathForReview(UUID pathId, ContentWorkflowActionRequest request) {
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.CONTENT_WRITE);
        UUID actorId = requireAuthenticatedUser().userId();
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        LearningPath path = learningPathRepository.findByIdAndTeacherIdForUpdate(pathId, effectiveTeacherId)
                .orElseThrow(() -> new BusinessException(ErrorCode.LEARNING_PATH_NOT_FOUND));

        String note = request != null ? request.note() : null;
        ContentTransitionResult transition = path.submitForReview(actorId, note, Instant.now());
        LearningPath saved = learningPathRepository.saveAndFlush(path);
        recordPathTransition(saved.getId(), effectiveTeacherId, transition);
        return toTeacherView(saved, loadCourseItemViews(pathId));
    }

    /**
     * Approves a learning path in PENDING_REVIEW (TEACHER owner only, separated from publish per CAT-006).
     */
    @Transactional
    public TeacherLearningPathView approveLearningPath(UUID pathId, ContentWorkflowActionRequest request) {
        UUID effectiveTeacherId = teacherScope.requireEffectiveTeacherId();
        AuthenticatedUser actor = requireAuthenticatedUser();
        boolean isOwner = isTeacherOwner(actor, effectiveTeacherId);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        LearningPath path = learningPathRepository.findByIdAndTeacherIdForUpdate(pathId, effectiveTeacherId)
                .orElseThrow(() -> new BusinessException(ErrorCode.LEARNING_PATH_NOT_FOUND));

        String note = request != null ? request.note() : null;
        ContentTransitionResult transition = path.approve(actor.userId(), isOwner, note, Instant.now());
        LearningPath saved = learningPathRepository.saveAndFlush(path);
        recordPathTransition(saved.getId(), effectiveTeacherId, transition);
        return toTeacherView(saved, loadCourseItemViews(pathId));
    }

    /**
     * Rejects a learning path in PENDING_REVIEW back to REJECTED with mandatory note (TEACHER owner only, CAT-006).
     */
    @Transactional
    public TeacherLearningPathView rejectLearningPath(UUID pathId, ContentWorkflowActionRequest request) {
        UUID effectiveTeacherId = teacherScope.requireEffectiveTeacherId();
        AuthenticatedUser actor = requireAuthenticatedUser();
        boolean isOwner = isTeacherOwner(actor, effectiveTeacherId);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        LearningPath path = learningPathRepository.findByIdAndTeacherIdForUpdate(pathId, effectiveTeacherId)
                .orElseThrow(() -> new BusinessException(ErrorCode.LEARNING_PATH_NOT_FOUND));

        String note = request != null ? request.note() : null;
        ContentTransitionResult transition = path.reject(actor.userId(), isOwner, note, Instant.now());
        LearningPath saved = learningPathRepository.saveAndFlush(path);
        recordPathTransition(saved.getId(), effectiveTeacherId, transition);
        return toTeacherView(saved, loadCourseItemViews(pathId));
    }

    /**
     * Publishes an APPROVED learning path (Space owner TEACHER only, BR-13, CAT-006).
     */
    @Transactional
    public TeacherLearningPathView publishLearningPath(UUID pathId) {
        UUID effectiveTeacherId = teacherScope.requireEffectiveTeacherId();
        AuthenticatedUser actor = requireAuthenticatedUser();
        boolean isOwner = isTeacherOwner(actor, effectiveTeacherId);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        LearningPath path = learningPathRepository.findByIdAndTeacherIdForUpdate(pathId, effectiveTeacherId)
                .orElseThrow(() -> new BusinessException(ErrorCode.LEARNING_PATH_NOT_FOUND));

        ContentTransitionResult transition = path.publish(actor.userId(), isOwner, Instant.now());
        LearningPath saved = learningPathRepository.saveAndFlush(path);
        recordPathTransition(saved.getId(), effectiveTeacherId, transition);

        return toTeacherView(saved, loadCourseItemViews(pathId));
    }

    @Transactional
    public TeacherLearningPathView directPublishLearningPath(UUID pathId, ContentWorkflowActionRequest request) {
        UUID effectiveTeacherId = teacherScope.requireEffectiveTeacherId();
        AuthenticatedUser actor = requireAuthenticatedUser();
        boolean isOwner = isTeacherOwner(actor, effectiveTeacherId);
        if (!isOwner) {
            throw new BusinessException(ErrorCode.MODERATOR_CANNOT_PUBLISH, "Only the owning TEACHER can direct-publish a learning path (BR-02)");
        }
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        LearningPath path = learningPathRepository.findByIdAndTeacherIdForUpdate(pathId, effectiveTeacherId)
                .orElseThrow(() -> new BusinessException(ErrorCode.LEARNING_PATH_NOT_FOUND));

        String note = (request != null && request.note() != null && !request.note().isBlank())
                ? request.note().trim()
                : "اعتماد ونشر مباشر بواسطة الأستاذ المالك";
        Instant now = Instant.now();

        if (path.getStatus() == com.elsaidi.TalebSaidi.catalog.domain.CourseStatus.DRAFT
                || path.getStatus() == com.elsaidi.TalebSaidi.catalog.domain.CourseStatus.REJECTED) {
            ContentTransitionResult tSubmit = path.submitForReview(actor.userId(), note, now);
            recordPathTransition(path.getId(), effectiveTeacherId, tSubmit);
        }
        if (path.getStatus() == com.elsaidi.TalebSaidi.catalog.domain.CourseStatus.PENDING_REVIEW) {
            ContentTransitionResult tApprove = path.approve(actor.userId(), true, note, now);
            recordPathTransition(path.getId(), effectiveTeacherId, tApprove);
        }
        if (path.getStatus() == com.elsaidi.TalebSaidi.catalog.domain.CourseStatus.APPROVED) {
            ContentTransitionResult tPublish = path.publish(actor.userId(), true, now);
            LearningPath saved = learningPathRepository.saveAndFlush(path);
            recordPathTransition(saved.getId(), effectiveTeacherId, tPublish);
            return toTeacherView(saved, loadCourseItemViews(pathId));
        }
        if (path.getStatus() == com.elsaidi.TalebSaidi.catalog.domain.CourseStatus.PUBLISHED) {
            return toTeacherView(path, loadCourseItemViews(pathId));
        }
        throw new BusinessException(ErrorCode.LEARNING_PATH_STATE_INVALID, "Cannot direct-publish learning path in status " + path.getStatus());
    }

    /**
     * Soft-archives a learning path (Space owner TEACHER only, BR-13).
     */
    @Transactional
    public TeacherLearningPathView archiveLearningPath(UUID pathId) {
        UUID effectiveTeacherId = teacherScope.requireEffectiveTeacherId();
        AuthenticatedUser actor = requireAuthenticatedUser();
        boolean isOwner = isTeacherOwner(actor, effectiveTeacherId);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        LearningPath path = learningPathRepository.findByIdAndTeacherIdForUpdate(pathId, effectiveTeacherId)
                .orElseThrow(() -> new BusinessException(ErrorCode.LEARNING_PATH_NOT_FOUND));

        ContentTransitionResult transition = path.archive(actor.userId(), isOwner, null, Instant.now());
        LearningPath saved = learningPathRepository.saveAndFlush(path);
        recordPathTransition(saved.getId(), effectiveTeacherId, transition);

        return toTeacherView(saved, loadCourseItemViews(pathId));
    }

    /**
     * Restores an archived learning path back to DRAFT (Space owner TEACHER only).
     */
    @Transactional
    public TeacherLearningPathView restoreLearningPathToDraft(UUID pathId) {
        UUID effectiveTeacherId = teacherScope.requireEffectiveTeacherId();
        AuthenticatedUser actor = requireAuthenticatedUser();
        boolean isOwner = isTeacherOwner(actor, effectiveTeacherId);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        LearningPath path = learningPathRepository.findByIdAndTeacherIdForUpdate(pathId, effectiveTeacherId)
                .orElseThrow(() -> new BusinessException(ErrorCode.LEARNING_PATH_NOT_FOUND));

        ContentTransitionResult transition = path.restoreToDraft(actor.userId(), isOwner, null, Instant.now());
        LearningPath saved = learningPathRepository.saveAndFlush(path);
        recordPathTransition(saved.getId(), effectiveTeacherId, transition);

        return toTeacherView(saved, loadCourseItemViews(pathId));
    }

    private void recordPathTransition(UUID pathId, UUID teacherId, ContentTransitionResult transition) {
        contentReviewTrailPublisher.publish(
                "PATH",
                pathId,
                transition.action().name(),
                transition.actorId(),
                transition.note(),
                transition.occurredAt()
        );
        auditTrailPublisher.publish(
                "LEARNING_PATH_" + transition.action().auditEventSuffix(),
                "LEARNING_PATH",
                pathId.toString(),
                Map.of(
                        "teacherId", teacherId.toString(),
                        "fromStatus", transition.fromStatus().name(),
                        "toStatus", transition.toStatus().name()
                )
        );
    }

    private AuthenticatedUser requireAuthenticatedUser() {
        return teacherScope.currentAuthenticatedUser()
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
    }

    private boolean isTeacherOwner(AuthenticatedUser actor, UUID effectiveTeacherId) {
        return "TEACHER".equalsIgnoreCase(actor.role()) && actor.userId().equals(effectiveTeacherId);
    }

    private List<LearningPathCourseItemView> loadCourseItemViews(UUID pathId) {
        List<LearningPathCourse> items = learningPathCourseRepository.findAllByPathIdOrderBySortOrderAsc(pathId);
        if (items.isEmpty()) {
            return List.of();
        }

        List<UUID> courseIds = items.stream().map(LearningPathCourse::getCourseId).toList();
        Map<UUID, Course> courseMap = courseRepository.findAllById(courseIds).stream()
                .collect(Collectors.toMap(Course::getId, Function.identity()));

        List<LearningPathCourseItemView> result = new ArrayList<>();
        for (LearningPathCourse item : items) {
            Course c = courseMap.get(item.getCourseId());
            if (c != null) {
                result.add(new LearningPathCourseItemView(
                        c.getId(),
                        c.getTitle(),
                        c.getSlug(),
                        c.getGradeLevel(),
                        c.getPriceMinor(),
                        c.getCurrency(),
                        c.getStatus(),
                        item.getSortOrder()
                ));
            }
        }
        return result;
    }

    private TeacherLearningPathView toTeacherView(LearningPath path, List<LearningPathCourseItemView> courses) {
        return new TeacherLearningPathView(
                path.getId(),
                path.getTeacherId(),
                path.getTitle(),
                path.getDescription(),
                path.getStatus(),
                path.getCreatedBy(),
                courses,
                path.getCreatedAt(),
                path.getUpdatedAt(),
                path.getVersion()
        );
    }
}
