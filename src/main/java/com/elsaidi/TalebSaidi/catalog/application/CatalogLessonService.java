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
    private final PrivateAttachmentStorage privateAttachmentStorage;
    private final AttachmentMagicValidator attachmentMagicValidator;
    private final SignedAttachmentService signedAttachmentService;
    private final com.elsaidi.TalebSaidi.common.config.AppProperties appProperties;
    private final com.elsaidi.TalebSaidi.media.application.MediaImageStorageService mediaImageStorageService;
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
                request.deliveryType(),
                request.contentText(),
                request.thumbnailKey(),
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
                request.deliveryType(),
                request.contentText(),
                request.thumbnailKey(),
                Boolean.TRUE.equals(request.clearThumbnail()),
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

    /**
     * Uploads a real PDF study attachment via multipart stream, enforcing server-side size limits,
     * magic-byte + trailer verification, safe display filename sanitization, and server-generated private storage key
     * (Wave 04 — ISS-05B / Section B).
     */
    @Transactional
    public LessonAttachmentView uploadPdfAttachment(
            UUID courseId,
            UUID lessonId,
            byte[] pdfBytes,
            String originalFileName,
            String displayTitle) {
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.CONTENT_WRITE);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        lockNonArchivedCourseOrThrow(courseId, effectiveTeacherId);
        Lesson lesson = lessonRepository.findByIdAndCourseIdForUpdate(lessonId, courseId)
                .orElseThrow(() -> new BusinessException(ErrorCode.LESSON_NOT_FOUND));
        lesson.requireEditableState();

        if (pdfBytes == null || pdfBytes.length == 0) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Uploaded PDF file must not be empty");
        }
        long maxBytes = appProperties.getAttachment().getMaxSizeBytes();
        if (pdfBytes.length > maxBytes) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED,
                    "PDF attachment exceeds maximum allowed size (" + maxBytes + " bytes)"
            );
        }

        // Verify %PDF- magic header + %%EOF trailer
        attachmentMagicValidator.validateMagicBytes(pdfBytes, "application/pdf");
        int tailStart = Math.max(0, pdfBytes.length - 1024);
        String tailAscii = new String(pdfBytes, tailStart, pdfBytes.length - tailStart, java.nio.charset.StandardCharsets.ISO_8859_1);
        if (!tailAscii.contains("%%EOF")) {
            throw new BusinessException(
                    ErrorCode.ATTACHMENT_MIME_SPOOFED,
                    "Uploaded PDF file is truncated or missing valid %%EOF structure"
            );
        }

        String safeName = sanitizePdfDisplayName(displayTitle != null && !displayTitle.isBlank() ? displayTitle : originalFileName);
        String serverFileKey = "attachments/" + effectiveTeacherId + "/" + courseId + "/" + lessonId + "/" + UUID.randomUUID() + ".pdf";

        privateAttachmentStorage.store(serverFileKey, pdfBytes, "application/pdf");

        LessonAttachment attachment = LessonAttachment.create(
                lesson.getId(),
                serverFileKey,
                safeName,
                "application/pdf",
                pdfBytes.length
        );
        LessonAttachment saved = attachmentRepository.saveAndFlush(attachment);

        auditTrailPublisher.publish(
                "LESSON_ATTACHMENT_UPLOADED",
                "LESSON",
                lesson.getId().toString(),
                Map.of(
                        "teacherId", effectiveTeacherId.toString(),
                        "attachmentId", saved.getId().toString(),
                        "contentType", "application/pdf",
                        "sizeBytes", saved.getSizeBytes()
                )
        );
        return toAttachmentView(saved);
    }

    @Transactional(readOnly = true)
    public com.elsaidi.TalebSaidi.catalog.api.AttachmentDownloadTicketView createTeacherAttachmentDownloadTicket(
            UUID courseId,
            UUID lessonId,
            UUID attachmentId) {
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.CONTENT_WRITE);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        courseRepository.findByIdAndTeacherId(courseId, effectiveTeacherId)
                .orElseThrow(() -> new BusinessException(ErrorCode.COURSE_NOT_FOUND));
        Lesson lesson = lessonRepository.findByIdAndCourseId(lessonId, courseId)
                .orElseThrow(() -> new BusinessException(ErrorCode.LESSON_NOT_FOUND));
        LessonAttachment attachment = attachmentRepository.findByIdAndLessonId(attachmentId, lesson.getId())
                .orElseThrow(() -> new BusinessException(ErrorCode.LESSON_ATTACHMENT_NOT_FOUND));

        String viewerRef = requireActorUserId().toString();
        return signedAttachmentService.mintDownloadTicket(courseId, attachment, viewerRef);
    }

    @Transactional
    public LessonView uploadLessonThumbnail(UUID courseId, UUID lessonId, byte[] rawBytes, String declaredContentType) {
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.CONTENT_WRITE);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        lockNonArchivedCourseOrThrow(courseId, effectiveTeacherId);
        Lesson lesson = lessonRepository.findByIdAndCourseIdForUpdate(lessonId, courseId)
                .orElseThrow(() -> new BusinessException(ErrorCode.LESSON_NOT_FOUND));

        String previousKey = lesson.getThumbnailKey();
        com.elsaidi.TalebSaidi.media.application.MediaImageStorageService.StoredImageInfo stored =
                mediaImageStorageService.storePublicImage(
                        com.elsaidi.TalebSaidi.media.application.MediaImageStorageService.PublicImageCategory.LESSON_THUMBNAILS,
                        lesson.getId(),
                        rawBytes,
                        declaredContentType
                );
        lesson.updateThumbnailKey(stored.storageKey());
        Lesson saved = lessonRepository.saveAndFlush(lesson);
        if (previousKey != null && !previousKey.equals(stored.storageKey())) {
            mediaImageStorageService.deleteByKeyIfExists(previousKey);
        }

        auditTrailPublisher.publish(
                "LESSON_THUMBNAIL_UPDATED",
                "LESSON",
                saved.getId().toString(),
                Map.of("teacherId", effectiveTeacherId.toString(), "courseId", courseId.toString(), "sizeBytes", stored.sizeBytes())
        );

        return loadFullView(saved, effectiveTeacherId);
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

        List<LessonAttachment> attachments = attachmentRepository.findAllByLessonIdOrderByCreatedAtAsc(lesson.getId());
        validateLessonPublishReadiness(lesson, attachments, effectiveTeacherId);

        String note = request != null ? request.note() : null;
        ContentTransitionResult transition = lesson.approve(actor.userId(), isOwner, note, Instant.now());
        Lesson saved = lessonRepository.saveAndFlush(lesson);
        recordTransition("LESSON", saved.getId(), effectiveTeacherId, courseId, transition);

        return toView(saved, attachments, resolveVideoSummaryOrNull(saved.getVideoAssetId(), effectiveTeacherId));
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

        List<LessonAttachment> attachments = attachmentRepository.findAllByLessonIdOrderByCreatedAtAsc(lesson.getId());
        validateLessonPublishReadiness(lesson, attachments, effectiveTeacherId);

        ContentTransitionResult transition = lesson.publish(actor.userId(), isOwner, Instant.now());
        Lesson saved = lessonRepository.saveAndFlush(lesson);
        recordTransition("LESSON", saved.getId(), effectiveTeacherId, courseId, transition);

        return toView(saved, attachments, resolveVideoSummaryOrNull(saved.getVideoAssetId(), effectiveTeacherId));
    }

    /**
     * Teacher-owner single-action direct publish for a lesson (DRAFT/REJECTED/PENDING_REVIEW/APPROVED -> PUBLISHED)
     * after enforcing all delivery-mode & media readiness invariants and recording full review + audit history
     * (Wave 04 — ISS-11.2, ISS-11.3, BR-02).
     */
    @Transactional
    public LessonView directPublishLesson(UUID courseId, UUID lessonId, ContentWorkflowActionRequest request) {
        UUID effectiveTeacherId = teacherScope.requireEffectiveTeacherId();
        AuthenticatedUser actor = requireAuthenticatedUser();
        boolean isOwner = isTeacherOwner(actor, effectiveTeacherId);
        if (!isOwner) {
            throw new BusinessException(ErrorCode.MODERATOR_CANNOT_PUBLISH, "Only the owning TEACHER can direct-publish a lesson (BR-02)");
        }
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        lockNonArchivedCourseOrThrow(courseId, effectiveTeacherId);
        Lesson lesson = lessonRepository.findByIdAndCourseIdForUpdate(lessonId, courseId)
                .orElseThrow(() -> new BusinessException(ErrorCode.LESSON_NOT_FOUND));

        List<LessonAttachment> attachments = attachmentRepository.findAllByLessonIdOrderByCreatedAtAsc(lesson.getId());
        validateLessonPublishReadiness(lesson, attachments, effectiveTeacherId);

        String note = (request != null && request.note() != null && !request.note().isBlank())
                ? request.note().trim()
                : "اعتماد ونشر مباشر بواسطة الأستاذ المالك";
        Instant now = Instant.now();

        if (lesson.getStatus() == com.elsaidi.TalebSaidi.catalog.domain.CourseStatus.DRAFT
                || lesson.getStatus() == com.elsaidi.TalebSaidi.catalog.domain.CourseStatus.REJECTED) {
            ContentTransitionResult tSubmit = lesson.submitForReview(actor.userId(), note, now);
            recordTransition("LESSON", lesson.getId(), effectiveTeacherId, courseId, tSubmit);
        }
        if (lesson.getStatus() == com.elsaidi.TalebSaidi.catalog.domain.CourseStatus.PENDING_REVIEW) {
            ContentTransitionResult tApprove = lesson.approve(actor.userId(), true, note, now);
            recordTransition("LESSON", lesson.getId(), effectiveTeacherId, courseId, tApprove);
        }
        if (lesson.getStatus() == com.elsaidi.TalebSaidi.catalog.domain.CourseStatus.APPROVED) {
            ContentTransitionResult tPublish = lesson.publish(actor.userId(), true, now);
            Lesson saved = lessonRepository.saveAndFlush(lesson);
            recordTransition("LESSON", saved.getId(), effectiveTeacherId, courseId, tPublish);
            return toView(saved, attachments, resolveVideoSummaryOrNull(saved.getVideoAssetId(), effectiveTeacherId));
        }
        if (lesson.getStatus() == com.elsaidi.TalebSaidi.catalog.domain.CourseStatus.PUBLISHED) {
            return toView(lesson, attachments, resolveVideoSummaryOrNull(lesson.getVideoAssetId(), effectiveTeacherId));
        }
        throw new BusinessException(ErrorCode.LESSON_STATE_INVALID, "Cannot direct-publish lesson in status " + lesson.getStatus());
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

    private void validateLessonPublishReadiness(
            Lesson lesson,
            List<LessonAttachment> attachments,
            UUID teacherId) {
        // 1. Any attached video asset MUST exist in tenant and be READY (UPLOADING/PROCESSING/FAILED/CANCELED always blocks publish!)
        if (lesson.getVideoAssetId() != null) {
            requireReadyVideoAsset(lesson.getVideoAssetId(), teacherId);
        }

        com.elsaidi.TalebSaidi.catalog.domain.LessonDeliveryType mode =
                lesson.getDeliveryType() != null
                        ? lesson.getDeliveryType()
                        : com.elsaidi.TalebSaidi.catalog.domain.LessonDeliveryType.VIDEO;

        boolean hasReadingContent = (lesson.getContentText() != null && !lesson.getContentText().isBlank())
                || (attachments != null && !attachments.isEmpty());

        switch (mode) {
            case VIDEO -> requireReadyVideoAsset(lesson.getVideoAssetId(), teacherId);
            case READING -> {
                if (!hasReadingContent) {
                    throw new BusinessException(
                            ErrorCode.LESSON_MEDIA_NOT_READY,
                            "Reading lesson requires approved reading text (contentText) or at least one valid study attachment before approval or publication"
                    );
                }
            }
            case MIXED -> {
                requireReadyVideoAsset(lesson.getVideoAssetId(), teacherId);
                if (!hasReadingContent) {
                    throw new BusinessException(
                            ErrorCode.LESSON_MEDIA_NOT_READY,
                            "Mixed lesson requires BOTH a READY video asset AND reading text or at least one valid study attachment"
                    );
                }
            }
        }
    }

    private static String sanitizePdfDisplayName(String rawName) {
        if (rawName == null || rawName.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Attachment filename must not be blank");
        }
        String trimmed = rawName.trim();
        if (trimmed.contains("..") || trimmed.contains("/") || trimmed.contains("\\") || trimmed.indexOf('\0') >= 0) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Attachment filename contains illegal path characters");
        }
        String cleaned = trimmed.replaceAll("[\\r\\n\"]", "_");
        if (!cleaned.toLowerCase(java.util.Locale.ROOT).endsWith(".pdf")) {
            cleaned = cleaned + ".pdf";
        }
        if (cleaned.length() > 200) {
            cleaned = cleaned.substring(0, 196) + ".pdf";
        }
        return cleaned;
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
                l.getDeliveryType(),
                l.getContentText(),
                l.getThumbnailKey(),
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
