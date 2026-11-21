package com.elsaidi.TalebSaidi.catalog.application;

import com.elsaidi.TalebSaidi.catalog.api.ContentWorkflowActionRequest;
import com.elsaidi.TalebSaidi.catalog.api.CreateLessonAttachmentRequest;
import com.elsaidi.TalebSaidi.catalog.api.CreateLessonRequest;
import com.elsaidi.TalebSaidi.catalog.api.LessonAttachmentView;
import com.elsaidi.TalebSaidi.catalog.api.LessonView;
import com.elsaidi.TalebSaidi.catalog.api.ReorderLessonsRequest;
import com.elsaidi.TalebSaidi.catalog.api.UpdateLessonRequest;
import com.elsaidi.TalebSaidi.catalog.domain.ContentTransitionResult;
import com.elsaidi.TalebSaidi.catalog.domain.Course;
import com.elsaidi.TalebSaidi.catalog.domain.CourseSection;
import com.elsaidi.TalebSaidi.catalog.domain.Lesson;
import com.elsaidi.TalebSaidi.catalog.domain.LessonAttachment;
import com.elsaidi.TalebSaidi.catalog.infrastructure.CourseRepository;
import com.elsaidi.TalebSaidi.catalog.infrastructure.CourseSectionRepository;
import com.elsaidi.TalebSaidi.catalog.infrastructure.LessonAttachmentRepository;
import com.elsaidi.TalebSaidi.catalog.infrastructure.LessonRepository;
import com.elsaidi.TalebSaidi.common.audit.AuditTrailPublisher;
import com.elsaidi.TalebSaidi.common.audit.ContentReviewTrailPublisher;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.common.security.StaffPermission;
import com.elsaidi.TalebSaidi.common.security.TeacherScope;
import com.elsaidi.TalebSaidi.common.security.TenantDatabaseSessionHelper;
import com.elsaidi.TalebSaidi.media.application.VideoAssetCatalogGateway;
import com.elsaidi.TalebSaidi.media.application.VideoAssetSummary;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Tenant-isolated application service managing {@link Lesson} entities, study attachments, atomic
 * ordering, decoupled {@code media} validation, soft-delete archival, and strict publishing workflow
 * transitions (CAT-003, CAT-006, BR-02, BR-13).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CatalogLessonService {

    private final CourseRepository courseRepository;
    private final CourseSectionRepository sectionRepository;
    private final LessonRepository lessonRepository;
    private final LessonAttachmentRepository attachmentRepository;
    private final VideoAssetCatalogGateway videoAssetCatalogGateway;
    private final TeacherScope teacherScope;
    private final TenantDatabaseSessionHelper tenantDbSessionHelper;
    private final AuditTrailPublisher auditTrailPublisher;
    private final ContentReviewTrailPublisher contentReviewTrailPublisher;

    @Transactional
    public LessonView createLesson(UUID courseId, UUID sectionId, CreateLessonRequest request) {
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.CONTENT_WRITE);
        UUID actorUserId = requireActorUserId();
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        Course course = lockNonArchivedCourseOrThrow(courseId, effectiveTeacherId);
        CourseSection section = sectionRepository.findByIdAndCourseId(sectionId, course.getId())
                .orElseThrow(() -> new BusinessException(ErrorCode.SECTION_NOT_FOUND));

        VideoAssetSummary videoSummary = null;
        if (request.videoAssetId() != null) {
            videoSummary = validateAssignableVideoAsset(request.videoAssetId(), effectiveTeacherId);
        }

        List<Lesson> existing = lessonRepository.findAllByCourseIdAndSectionIdOrderBySortOrderAscCreatedAtAsc(
                course.getId(), section.getId());

        int targetOrder = request.sortOrder() != null ? request.sortOrder() : existing.size();
        if (targetOrder > existing.size()) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED,
                    "sortOrder (" + targetOrder + ") exceeds valid insertion range 0.." + existing.size()
            );
        }

        boolean isFreePreview = Boolean.TRUE.equals(request.freePreview());
        Lesson created = Lesson.createDraft(
                course.getId(),
                section.getId(),
                actorUserId,
                request.title(),
                request.description(),
                targetOrder,
                isFreePreview,
                request.maxViews(),
                request.videoAssetId()
        );

        List<Lesson> reordered = new ArrayList<>(existing);
        reordered.add(targetOrder, created);
        for (int i = 0; i < reordered.size(); i++) {
            reordered.get(i).updateSortOrder(i);
        }
        List<Lesson> savedAll = lessonRepository.saveAllAndFlush(reordered);
        Lesson savedCreated = savedAll.get(targetOrder);

        auditTrailPublisher.publish(
                "LESSON_CREATED",
                "LESSON",
                savedCreated.getId().toString(),
                Map.of(
                        "teacherId", effectiveTeacherId.toString(),
                        "courseId", course.getId().toString(),
                        "sectionId", section.getId().toString(),
                        "freePreview", isFreePreview
                )
        );
        log.info("Created draft lesson id={} courseId={} sectionId={} teacherId={}",
                savedCreated.getId(), course.getId(), section.getId(), effectiveTeacherId);

        return toView(savedCreated, List.of(), videoSummary);
    }

    @Transactional(readOnly = true)
    public List<LessonView> listCourseLessons(UUID courseId, UUID sectionId) {
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.CONTENT_WRITE);
        courseRepository.findByIdAndTeacherId(courseId, effectiveTeacherId)
                .orElseThrow(() -> new BusinessException(ErrorCode.COURSE_NOT_FOUND));

        List<Lesson> lessons;
        if (sectionId != null) {
            sectionRepository.findByIdAndCourseId(sectionId, courseId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.SECTION_NOT_FOUND));
            lessons = lessonRepository.findAllByCourseIdAndSectionIdOrderBySortOrderAscCreatedAtAsc(courseId, sectionId);
        } else {
            lessons = lessonRepository.findAllByCourseIdOrderBySectionIdAscSortOrderAscCreatedAtAsc(courseId);
        }

        if (lessons.isEmpty()) {
            return List.of();
        }

        List<UUID> lessonIds = lessons.stream().map(Lesson::getId).toList();
        Map<UUID, List<LessonAttachment>> attachmentsByLesson = attachmentRepository
                .findAllByLessonIdInOrderByCreatedAtAsc(lessonIds)
                .stream()
                .collect(Collectors.groupingBy(LessonAttachment::getLessonId));

        return lessons.stream()
                .map(l -> toView(
                        l,
                        attachmentsByLesson.getOrDefault(l.getId(), List.of()),
                        resolveVideoSummaryOrNull(l.getVideoAssetId(), effectiveTeacherId)
                ))
                .toList();
    }

    @Transactional(readOnly = true)
    public LessonView getLesson(UUID courseId, UUID lessonId) {
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.CONTENT_WRITE);
        courseRepository.findByIdAndTeacherId(courseId, effectiveTeacherId)
                .orElseThrow(() -> new BusinessException(ErrorCode.COURSE_NOT_FOUND));

        Lesson lesson = lessonRepository.findByIdAndCourseId(lessonId, courseId)
                .orElseThrow(() -> new BusinessException(ErrorCode.LESSON_NOT_FOUND));

        List<LessonAttachment> attachments = attachmentRepository.findAllByLessonIdOrderByCreatedAtAsc(lesson.getId());
        VideoAssetSummary video = resolveVideoSummaryOrNull(lesson.getVideoAssetId(), effectiveTeacherId);
        return toView(lesson, attachments, video);
    }

    @Transactional
    public LessonView updateLesson(UUID courseId, UUID lessonId, UpdateLessonRequest request) {
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.CONTENT_WRITE);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        lockNonArchivedCourseOrThrow(courseId, effectiveTeacherId);
        Lesson lesson = lessonRepository.findByIdAndCourseIdForUpdate(lessonId, courseId)
                .orElseThrow(() -> new BusinessException(ErrorCode.LESSON_NOT_FOUND));

        if (request.version() != null && !Objects.equals(request.version(), lesson.getVersion())) {
            throw new BusinessException(ErrorCode.CONCURRENCY_CONFLICT);
        }

        boolean clearVideo = Boolean.TRUE.equals(request.clearVideoAsset());
        if (!clearVideo && request.videoAssetId() != null) {
            validateAssignableVideoAsset(request.videoAssetId(), effectiveTeacherId);
        }

        lesson.updateDraftDetails(
                request.title(),
                request.description(),
                request.freePreview(),
                request.maxViews(),
                Boolean.TRUE.equals(request.clearMaxViews()),
                request.videoAssetId(),
                clearVideo
        );

        Lesson saved = lessonRepository.saveAndFlush(lesson);

        auditTrailPublisher.publish(
                "LESSON_UPDATED",
                "LESSON",
                saved.getId().toString(),
                Map.of(
                        "teacherId", effectiveTeacherId.toString(),
                        "courseId", courseId.toString(),
                        "freePreview", saved.isFreePreview()
                )
        );

        List<LessonAttachment> attachments = attachmentRepository.findAllByLessonIdOrderByCreatedAtAsc(saved.getId());
        return toView(saved, attachments, resolveVideoSummaryOrNull(saved.getVideoAssetId(), effectiveTeacherId));
    }

    @Transactional
    public List<LessonView> reorderLessons(UUID courseId, UUID sectionId, ReorderLessonsRequest request) {
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.CONTENT_WRITE);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        lockNonArchivedCourseOrThrow(courseId, effectiveTeacherId);
        sectionRepository.findByIdAndCourseId(sectionId, courseId)
                .orElseThrow(() -> new BusinessException(ErrorCode.SECTION_NOT_FOUND));

        List<Lesson> existing = lessonRepository.findAllByCourseIdAndSectionIdOrderBySortOrderAscCreatedAtAsc(courseId, sectionId);
        List<UUID> requestedIds = request.lessonIds();
        Set<UUID> uniqueRequested = new HashSet<>(requestedIds);

        if (uniqueRequested.size() != requestedIds.size()) {
            throw new BusinessException(ErrorCode.LESSON_REORDER_INVALID, "Duplicate lesson IDs are not allowed");
        }

        Map<UUID, Lesson> byId = new HashMap<>();
        for (Lesson lesson : existing) {
            byId.put(lesson.getId(), lesson);
        }

        if (requestedIds.size() != existing.size() || !uniqueRequested.equals(byId.keySet())) {
            throw new BusinessException(
                    ErrorCode.LESSON_REORDER_INVALID,
                    "Reorder list must contain exact unique lesson IDs belonging to section " + sectionId
            );
        }

        List<Lesson> updated = new ArrayList<>(requestedIds.size());
        for (int i = 0; i < requestedIds.size(); i++) {
            Lesson lesson = byId.get(requestedIds.get(i));
            lesson.updateSortOrder(i);
            updated.add(lesson);
        }
        lessonRepository.saveAllAndFlush(updated);

        auditTrailPublisher.publish(
                "LESSONS_REORDERED",
                "COURSE_SECTION",
                sectionId.toString(),
                Map.of(
                        "teacherId", effectiveTeacherId.toString(),
                        "courseId", courseId.toString(),
                        "lessonCount", updated.size()
                )
        );

        Map<UUID, List<LessonAttachment>> attachmentsByLesson = attachmentRepository
                .findAllByLessonIdInOrderByCreatedAtAsc(requestedIds)
                .stream()
                .collect(Collectors.groupingBy(LessonAttachment::getLessonId));

        return updated.stream()
                .map(l -> toView(
                        l,
                        attachmentsByLesson.getOrDefault(l.getId(), List.of()),
                        resolveVideoSummaryOrNull(l.getVideoAssetId(), effectiveTeacherId)
                ))
                .toList();
    }

    // ==================== Attachments (CAT-003) ====================

    @Transactional
    public LessonAttachmentView addAttachment(UUID courseId, UUID lessonId, CreateLessonAttachmentRequest request) {
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.CONTENT_WRITE);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        lockNonArchivedCourseOrThrow(courseId, effectiveTeacherId);
        Lesson lesson = lessonRepository.findByIdAndCourseIdForUpdate(lessonId, courseId)
                .orElseThrow(() -> new BusinessException(ErrorCode.LESSON_NOT_FOUND));
        lesson.requireEditableState();

        LessonAttachment attachment = LessonAttachment.create(
                lesson.getId(),
                request.fileKey(),
                request.fileName(),
                request.contentType(),
                request.sizeBytes()
        );
        LessonAttachment saved = attachmentRepository.saveAndFlush(attachment);

        auditTrailPublisher.publish(
                "LESSON_ATTACHMENT_ADDED",
                "LESSON",
                lesson.getId().toString(),
                Map.of(
                        "teacherId", effectiveTeacherId.toString(),
                        "attachmentId", saved.getId().toString(),
                        "contentType", saved.getContentType(),
                        "sizeBytes", saved.getSizeBytes()
                )
        );
        return toAttachmentView(saved);
    }

    @Transactional(readOnly = true)
    public List<LessonAttachmentView> listAttachments(UUID courseId, UUID lessonId) {
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.CONTENT_WRITE);
        courseRepository.findByIdAndTeacherId(courseId, effectiveTeacherId)
                .orElseThrow(() -> new BusinessException(ErrorCode.COURSE_NOT_FOUND));
        lessonRepository.findByIdAndCourseId(lessonId, courseId)
                .orElseThrow(() -> new BusinessException(ErrorCode.LESSON_NOT_FOUND));

        return attachmentRepository.findAllByLessonIdOrderByCreatedAtAsc(lessonId).stream()
                .map(this::toAttachmentView)
                .toList();
    }

    @Transactional
    public void removeAttachment(UUID courseId, UUID lessonId, UUID attachmentId) {
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.CONTENT_WRITE);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        lockNonArchivedCourseOrThrow(courseId, effectiveTeacherId);
        Lesson lesson = lessonRepository.findByIdAndCourseIdForUpdate(lessonId, courseId)
                .orElseThrow(() -> new BusinessException(ErrorCode.LESSON_NOT_FOUND));
        lesson.requireEditableState();

        LessonAttachment attachment = attachmentRepository.findByIdAndLessonId(attachmentId, lesson.getId())
                .orElseThrow(() -> new BusinessException(ErrorCode.LESSON_ATTACHMENT_NOT_FOUND));
        attachmentRepository.delete(attachment);
        attachmentRepository.flush();

        auditTrailPublisher.publish(
                "LESSON_ATTACHMENT_REMOVED",
                "LESSON",
                lesson.getId().toString(),
                Map.of(
                        "teacherId", effectiveTeacherId.toString(),
                        "attachmentId", attachmentId.toString()
                )
        );
    }

    // ==================== Publishing Workflow State Machine (CAT-006 + CAT-003 DoD) ====================

    @Transactional
    public LessonView submitLessonForReview(UUID courseId, UUID lessonId, ContentWorkflowActionRequest request) {
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.CONTENT_WRITE);
        UUID actorId = requireActorUserId();
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        lockNonArchivedCourseOrThrow(courseId, effectiveTeacherId);
        Lesson lesson = lessonRepository.findByIdAndCourseIdForUpdate(lessonId, courseId)
                .orElseThrow(() -> new BusinessException(ErrorCode.LESSON_NOT_FOUND));

        if (lesson.getVideoAssetId() != null) {
            validateAssignableVideoAsset(lesson.getVideoAssetId(), effectiveTeacherId);
        }

        String note = request != null ? request.note() : null;
        ContentTransitionResult transition = lesson.submitForReview(actorId, note, Instant.now());
        Lesson saved = lessonRepository.saveAndFlush(lesson);
        recordTransition("LESSON", saved.getId(), effectiveTeacherId, courseId, transition);

        return loadFullView(saved, effectiveTeacherId);
    }

    /**
     * Approves a lesson in {@code PENDING_REVIEW} (TEACHER owner only, separated from publish per CAT-006).
     * Enforces CAT-003 DoD: a valid READY video asset owned by the teacher must be attached.
     */
    @Transactional
    public LessonView approveLesson(UUID courseId, UUID lessonId, ContentWorkflowActionRequest request) {
        UUID effectiveTeacherId = teacherScope.requireEffectiveTeacherId();
        AuthenticatedUser actor = requireAuthenticatedUser();
        boolean isOwner = isTeacherOwner(actor, effectiveTeacherId);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        lockNonArchivedCourseOrThrow(courseId, effectiveTeacherId);
        Lesson lesson = lessonRepository.findByIdAndCourseIdForUpdate(lessonId, courseId)
                .orElseThrow(() -> new BusinessException(ErrorCode.LESSON_NOT_FOUND));

        // Enforce media readiness policy (CAT-003 DoD)
        requireReadyVideoAsset(lesson.getVideoAssetId(), effectiveTeacherId);

        String note = request != null ? request.note() : null;
        ContentTransitionResult transition = lesson.approve(actor.userId(), isOwner, note, Instant.now());
        Lesson saved = lessonRepository.saveAndFlush(lesson);
        recordTransition("LESSON", saved.getId(), effectiveTeacherId, courseId, transition);

        return loadFullView(saved, effectiveTeacherId);
    }

    @Transactional
    public LessonView rejectLesson(UUID courseId, UUID lessonId, ContentWorkflowActionRequest request) {
        UUID effectiveTeacherId = teacherScope.requireEffectiveTeacherId();
        AuthenticatedUser actor = requireAuthenticatedUser();
        boolean isOwner = isTeacherOwner(actor, effectiveTeacherId);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        lockNonArchivedCourseOrThrow(courseId, effectiveTeacherId);
        Lesson lesson = lessonRepository.findByIdAndCourseIdForUpdate(lessonId, courseId)
                .orElseThrow(() -> new BusinessException(ErrorCode.LESSON_NOT_FOUND));

        String note = request != null ? request.note() : null;
        ContentTransitionResult transition = lesson.reject(actor.userId(), isOwner, note, Instant.now());
        Lesson saved = lessonRepository.saveAndFlush(lesson);
        recordTransition("LESSON", saved.getId(), effectiveTeacherId, courseId, transition);

        return loadFullView(saved, effectiveTeacherId);
    }

    /**
     * Publishes an {@code APPROVED} lesson (TEACHER owner only, separated from approve per CAT-006).
     * Re-verifies media readiness live before making the lesson publicly/student-accessible (CAT-003 DoD).
     */
    @Transactional
    public LessonView publishLesson(UUID courseId, UUID lessonId) {
        UUID effectiveTeacherId = teacherScope.requireEffectiveTeacherId();
        AuthenticatedUser actor = requireAuthenticatedUser();
        boolean isOwner = isTeacherOwner(actor, effectiveTeacherId);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        lockNonArchivedCourseOrThrow(courseId, effectiveTeacherId);
        Lesson lesson = lessonRepository.findByIdAndCourseIdForUpdate(lessonId, courseId)
                .orElseThrow(() -> new BusinessException(ErrorCode.LESSON_NOT_FOUND));

        // Re-verify video readiness live at publication time (CAT-003 DoD)
        requireReadyVideoAsset(lesson.getVideoAssetId(), effectiveTeacherId);

        ContentTransitionResult transition = lesson.publish(actor.userId(), isOwner, Instant.now());
        Lesson saved = lessonRepository.saveAndFlush(lesson);
        recordTransition("LESSON", saved.getId(), effectiveTeacherId, courseId, transition);

        return loadFullView(saved, effectiveTeacherId);
    }

    /**
     * Logical soft-delete / archival of a lesson (TEACHER owner only, CAT-003 + BR-13).
     */
    @Transactional
    public LessonView softDeleteLesson(UUID courseId, UUID lessonId, ContentWorkflowActionRequest request) {
        UUID effectiveTeacherId = teacherScope.requireEffectiveTeacherId();
        AuthenticatedUser actor = requireAuthenticatedUser();
        boolean isOwner = isTeacherOwner(actor, effectiveTeacherId);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        courseRepository.findByIdAndTeacherIdForUpdate(courseId, effectiveTeacherId)
                .orElseThrow(() -> new BusinessException(ErrorCode.COURSE_NOT_FOUND));
        Lesson lesson = lessonRepository.findByIdAndCourseIdForUpdate(lessonId, courseId)
                .orElseThrow(() -> new BusinessException(ErrorCode.LESSON_NOT_FOUND));

        String note = request != null ? request.note() : null;
        ContentTransitionResult transition = lesson.softDelete(actor.userId(), isOwner, note, Instant.now());
        Lesson saved = lessonRepository.saveAndFlush(lesson);
        recordTransition("LESSON", saved.getId(), effectiveTeacherId, courseId, transition);

        return loadFullView(saved, effectiveTeacherId);
    }

    @Transactional
    public LessonView restoreLessonToDraft(UUID courseId, UUID lessonId, ContentWorkflowActionRequest request) {
        UUID effectiveTeacherId = teacherScope.requireEffectiveTeacherId();
        AuthenticatedUser actor = requireAuthenticatedUser();
        boolean isOwner = isTeacherOwner(actor, effectiveTeacherId);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        lockNonArchivedCourseOrThrow(courseId, effectiveTeacherId);
        Lesson lesson = lessonRepository.findByIdAndCourseIdForUpdate(lessonId, courseId)
                .orElseThrow(() -> new BusinessException(ErrorCode.LESSON_NOT_FOUND));

        String note = request != null ? request.note() : null;
        ContentTransitionResult transition = lesson.restoreToDraft(actor.userId(), isOwner, note, Instant.now());
        Lesson saved = lessonRepository.saveAndFlush(lesson);
        recordTransition("LESSON", saved.getId(), effectiveTeacherId, courseId, transition);

        return loadFullView(saved, effectiveTeacherId);
    }

    // ==================== Internal Helpers ====================

    private Course lockNonArchivedCourseOrThrow(UUID courseId, UUID teacherId) {
        Course course = courseRepository.findByIdAndTeacherIdForUpdate(courseId, teacherId)
                .orElseThrow(() -> new BusinessException(ErrorCode.COURSE_NOT_FOUND));
        if (course.isArchived()) {
            throw new BusinessException(ErrorCode.COURSE_STATE_INVALID, "Cannot modify lessons of an ARCHIVED course");
        }
        return course;
    }

    private VideoAssetSummary validateAssignableVideoAsset(UUID videoAssetId, UUID teacherId) {
        VideoAssetSummary summary = videoAssetCatalogGateway.findAssetForTeacher(videoAssetId, teacherId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.LESSON_VIDEO_ASSET_INVALID,
                        "Video asset " + videoAssetId + " was not found in your teacher space"
                ));
        if (summary.isFailed()) {
            throw new BusinessException(
                    ErrorCode.LESSON_VIDEO_ASSET_INVALID,
                    "Video asset " + videoAssetId + " failed processing and cannot be attached to a lesson"
            );
        }
        return summary;
    }

    private void requireReadyVideoAsset(UUID videoAssetId, UUID teacherId) {
        if (videoAssetId == null) {
            throw new BusinessException(
                    ErrorCode.LESSON_MEDIA_NOT_READY,
                    "Lesson must have an attached READY video asset before approval or publication"
            );
        }
        VideoAssetSummary summary = videoAssetCatalogGateway.findAssetForTeacher(videoAssetId, teacherId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.LESSON_MEDIA_NOT_READY,
                        "Attached video asset was not found in teacher space"
                ));
        if (!summary.isReady()) {
            throw new BusinessException(
                    ErrorCode.LESSON_MEDIA_NOT_READY,
                    "Attached video asset is currently " + summary.status() + " and must be READY before approval or publication"
            );
        }
    }

    private VideoAssetSummary resolveVideoSummaryOrNull(UUID videoAssetId, UUID teacherId) {
        if (videoAssetId == null) {
            return null;
        }
        return videoAssetCatalogGateway.findAssetForTeacher(videoAssetId, teacherId).orElse(null);
    }

    private void recordTransition(
            String entityType,
            UUID entityId,
            UUID teacherId,
            UUID courseId,
            ContentTransitionResult transition) {
        contentReviewTrailPublisher.publish(
                entityType,
                entityId,
                transition.action().name(),
                transition.actorId(),
                transition.note(),
                transition.occurredAt()
        );
        auditTrailPublisher.publish(
                entityType + "_" + transition.action().auditEventSuffix(),
                entityType,
                entityId.toString(),
                Map.of(
                        "teacherId", teacherId.toString(),
                        "courseId", courseId.toString(),
                        "fromStatus", transition.fromStatus().name(),
                        "toStatus", transition.toStatus().name()
                )
        );
    }

    private AuthenticatedUser requireAuthenticatedUser() {
        return teacherScope.currentAuthenticatedUser()
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
    }

    private UUID requireActorUserId() {
        return requireAuthenticatedUser().userId();
    }

    private boolean isTeacherOwner(AuthenticatedUser actor, UUID effectiveTeacherId) {
        return "TEACHER".equalsIgnoreCase(actor.role()) && actor.userId().equals(effectiveTeacherId);
    }

    private LessonView loadFullView(Lesson lesson, UUID teacherId) {
        List<LessonAttachment> attachments = attachmentRepository.findAllByLessonIdOrderByCreatedAtAsc(lesson.getId());
        VideoAssetSummary video = resolveVideoSummaryOrNull(lesson.getVideoAssetId(), teacherId);
        return toView(lesson, attachments, video);
    }

    private LessonView toView(Lesson l, List<LessonAttachment> attachments, VideoAssetSummary video) {
        List<LessonAttachmentView> attachmentViews = attachments.stream()
                .map(this::toAttachmentView)
                .toList();
        return new LessonView(
                l.getId(),
                l.getCourseId(),
                l.getSectionId(),
                l.getTitle(),
                l.getDescription(),
                l.getSortOrder(),
                l.isFreePreview(),
                l.getMaxViews(),
                l.getVideoAssetId(),
                video != null ? video.status().name() : null,
                video != null ? video.durationSec() : null,
                l.getStatus(),
                l.getCreatedBy(),
                l.getSubmittedBy(),
                l.getSubmittedAt(),
                l.getReviewedBy(),
                l.getReviewedAt(),
                l.getApprovedBy(),
                l.getApprovedAt(),
                l.getReviewNote(),
                l.getPublishedBy(),
                l.getPublishedAt(),
                l.getArchivedBy(),
                l.getArchivedAt(),
                l.getDeletedAt(),
                attachmentViews,
                l.getCreatedAt(),
                l.getUpdatedAt(),
                l.getVersion()
        );
    }

    private LessonAttachmentView toAttachmentView(LessonAttachment a) {
        return new LessonAttachmentView(
                a.getId(),
                a.getLessonId(),
                a.getFileKey(),
                a.getFileName(),
                a.getContentType(),
                a.getSizeBytes(),
                a.getCreatedAt()
        );
    }
}
