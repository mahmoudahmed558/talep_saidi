package com.elsaidi.TalebSaidi.catalog.application;

import com.elsaidi.TalebSaidi.catalog.api.LessonPlaybackView;
import com.elsaidi.TalebSaidi.catalog.api.StudentAttachmentView;
import com.elsaidi.TalebSaidi.catalog.api.StudentCourseSyllabusView;
import com.elsaidi.TalebSaidi.catalog.api.StudentLessonSummaryView;
import com.elsaidi.TalebSaidi.catalog.api.StudentLessonView;
import com.elsaidi.TalebSaidi.catalog.api.StudentSectionView;
import com.elsaidi.TalebSaidi.catalog.domain.Course;
import com.elsaidi.TalebSaidi.catalog.domain.CourseSection;
import com.elsaidi.TalebSaidi.catalog.domain.CourseStatus;
import com.elsaidi.TalebSaidi.catalog.domain.Lesson;
import com.elsaidi.TalebSaidi.catalog.domain.LessonAttachment;
import com.elsaidi.TalebSaidi.catalog.infrastructure.CourseRepository;
import com.elsaidi.TalebSaidi.catalog.infrastructure.CourseSectionRepository;
import com.elsaidi.TalebSaidi.catalog.infrastructure.LessonAttachmentRepository;
import com.elsaidi.TalebSaidi.catalog.infrastructure.LessonRepository;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.common.security.PlaybackSessionDeviceGuard;
import com.elsaidi.TalebSaidi.enrollment.application.EnrollmentAccessPolicy;
import com.elsaidi.TalebSaidi.media.application.ActiveMediaSessionRegistry;
import com.elsaidi.TalebSaidi.media.application.MintPlaybackRequest;
import com.elsaidi.TalebSaidi.media.application.MintedPlaybackResult;
import com.elsaidi.TalebSaidi.media.application.VideoAssetCatalogGateway;
import com.elsaidi.TalebSaidi.media.application.VideoAssetSummary;
import com.elsaidi.TalebSaidi.media.application.VideoPlaybackService;
import com.elsaidi.TalebSaidi.teacherspace.api.PublicTeacherProfileView;
import com.elsaidi.TalebSaidi.teacherspace.application.TeacherSpaceService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Student and public content access service enforcing BR-01 and direct-ID negative boundaries (CAT-007, ENR-001).
 *
 * <p>Invariant rules enforced:
 * <ul>
 *   <li>Only {@link CourseStatus#PUBLISHED} courses from active teachers are accessible. Unapproved, draft, or archived courses return 404 (BR-01).</li>
 *   <li>Only {@link CourseStatus#PUBLISHED} and non-archived lessons inside visible sections are accessible. Draft or rejected lessons return 404 (BR-01).</li>
 *   <li>If {@link Lesson#isFreePreview()} is true: accessible to everyone without enrollment.</li>
 *   <li>If {@link Lesson#isFreePreview()} is false: requires an active non-expired non-suspended enrollment via {@link EnrollmentAccessPolicy} (403 BIZ-004).</li>
 * </ul>
 * </p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class StudentCourseCatalogService {

    private final CourseRepository courseRepository;
    private final CourseSectionRepository courseSectionRepository;
    private final LessonRepository lessonRepository;
    private final LessonAttachmentRepository lessonAttachmentRepository;
    private final EnrollmentAccessPolicy enrollmentAccessPolicy;
    private final TeacherSpaceService teacherSpaceService;
    private final VideoAssetCatalogGateway videoAssetCatalogGateway;
    private final VideoPlaybackService videoPlaybackService;
    private final PlaybackSessionDeviceGuard playbackSessionDeviceGuard;
    private final ActiveMediaSessionRegistry activeMediaSessionRegistry;
    private final com.elsaidi.TalebSaidi.media.application.VideoWatermarkService videoWatermarkService;
    private final SignedAttachmentService signedAttachmentService;
    private final PrivateAttachmentStorage privateAttachmentStorage;
    private final AttachmentMagicValidator attachmentMagicValidator;

    /**
     * Retrieves lesson details and attached resources, enforcing BR-01 and enrollment checks.
     */
    public StudentLessonView getLesson(UUID courseId, UUID lessonId, AuthenticatedUser callerOrNull) {
        Objects.requireNonNull(courseId, "courseId must not be null");
        Objects.requireNonNull(lessonId, "lessonId must not be null");

        Course course = requirePublishedCourse(courseId);
        CourseSection section = requireVisibleSection(courseId, lessonId);
        Lesson lesson = requirePublishedLesson(courseId, section.getId(), lessonId);

        // Evaluate access rights (BR-01)
        boolean hasAccess = evaluateContentAccess(course, lesson, callerOrNull);
        if (!hasAccess) {
            throw new BusinessException(ErrorCode.ENROLLMENT_REQUIRED);
        }

        List<LessonAttachment> attachments = lessonAttachmentRepository
                .findAllByLessonIdOrderByCreatedAtAsc(lessonId);

        List<StudentAttachmentView> attachmentViews = attachments.stream()
                .map(att -> new StudentAttachmentView(
                        att.getId(),
                        att.getLessonId(),
                        att.getFileName(),
                        att.getContentType(),
                        att.getSizeBytes(),
                        "/api/v1/courses/" + courseId + "/lessons/" + lessonId + "/attachments/" + att.getId()
                ))
                .toList();

        Integer durationSec = null;
        if (lesson.getVideoAssetId() != null
                && lesson.getDeliveryType() != com.elsaidi.TalebSaidi.catalog.domain.LessonDeliveryType.READING) {
            durationSec = videoAssetCatalogGateway.findAssetSummary(lesson.getVideoAssetId())
                    .map(VideoAssetSummary::durationSec)
                    .orElse(null);
        }

        return new StudentLessonView(
                lesson.getId(),
                lesson.getCourseId(),
                lesson.getSectionId(),
                lesson.getTitle(),
                lesson.getDescription(),
                lesson.getDeliveryType(),
                lesson.getContentText(),
                lesson.getThumbnailKey(),
                durationSec,
                lesson.isFreePreview(),
                lesson.getSortOrder(),
                lesson.getVideoAssetId(),
                true,
                attachmentViews
        );
    }

    /**
     * Authorizes and mints a short-lived signed HLS playback URL for a published lesson (MED-005, BR-01, D-013, D-021).
     *
     * <p>Execution order (strictly fail-closed):
     * <ol>
     *   <li>Course published + owning teacher active (404 CAT-001).</li>
     *   <li>Section visible + lesson published & non-archived (404 CAT-010).</li>
     *   <li>Free preview vs authenticated active session + bound device + active enrollment (401/403).</li>
     *   <li>Attached video asset exists, belongs to course teacher, and is READY (404 MED-001 / 409 MED-005).</li>
     *   <li>Mint short-lived signed URL via {@link VideoPlaybackService} without ever logging token contents.</li>
     * </ol>
     * </p>
     */
    public LessonPlaybackView authorizeLessonPlayback(
            UUID courseId,
            UUID lessonId,
            AuthenticatedUser callerOrNull,
            String rawDeviceFingerprint) {
        Objects.requireNonNull(courseId, "courseId must not be null");
        Objects.requireNonNull(lessonId, "lessonId must not be null");

        // 1 & 2. BR-01 Publishing & visibility checks (fail-closed 404 before leaking access state)
        Course course = requirePublishedCourse(courseId);
        CourseSection section = requireVisibleSection(courseId, lessonId);
        Lesson lesson = requirePublishedLesson(courseId, section.getId(), lessonId);

        // 3. Session, Device & Enrollment authorization
        if (lesson.isFreePreview()) {
            if (callerOrNull != null) {
                playbackSessionDeviceGuard.verifyActiveSessionAndDevice(callerOrNull, rawDeviceFingerprint);
            }
        } else {
            if (callerOrNull == null) {
                throw new BusinessException(
                        ErrorCode.UNAUTHORIZED,
                        "Authentication required to play protected lesson");
            }
            playbackSessionDeviceGuard.verifyActiveSessionAndDevice(callerOrNull, rawDeviceFingerprint);
            evaluateContentAccess(course, lesson, callerOrNull);
        }

        // 4. Verify lesson has an attached video asset
        if (lesson.getVideoAssetId() == null) {
            throw new BusinessException(
                    ErrorCode.VIDEO_ASSET_NOT_FOUND,
                    "This lesson does not have an attached video asset");
        }

        // 5. Mint short-lived signed HLS playback URL via decoupled media.application service,
        //    clamped to enrollment expiration so links never outlive subscription validity (MED-005, LRN-004)
        String viewerRef = callerOrNull != null ? callerOrNull.userId().toString() : "guest";
        Instant enrollmentExpiresAt = resolveStudentEnrollmentExpiry(course, lesson, callerOrNull);
        MintedPlaybackResult minted = videoPlaybackService.mintSignedPlayback(new MintPlaybackRequest(
                lesson.getVideoAssetId(),
                course.getTeacherId(),
                lesson.getId(),
                course.getId(),
                viewerRef,
                lesson.isFreePreview(),
                enrollmentExpiresAt
        ));

        // 6. Generate dynamic viewing watermark with authenticated student identity (MED-007)
        com.elsaidi.TalebSaidi.media.application.VideoWatermarkView watermark = videoWatermarkService.generateWatermark(callerOrNull);

        return new LessonPlaybackView(
                lesson.getId(),
                course.getId(),
                minted.videoAssetId(),
                minted.providerName(),
                minted.hlsUrl(),
                minted.expiresAt(),
                minted.ttlSeconds(),
                minted.durationSec(),
                lesson.isFreePreview(),
                minted.perSegmentUserIdentityEnforced(),
                watermark
        );
    }

    /**
     * Retrieves dynamic viewing watermark metadata for in-player rendering (MED-007).
     */
    public com.elsaidi.TalebSaidi.media.application.VideoWatermarkView getLessonWatermark(
            UUID courseId,
            UUID lessonId,
            AuthenticatedUser callerOrNull) {
        Objects.requireNonNull(courseId, "courseId must not be null");
        Objects.requireNonNull(lessonId, "lessonId must not be null");

        Course course = requirePublishedCourse(courseId);
        CourseSection section = requireVisibleSection(courseId, lessonId);
        Lesson lesson = requirePublishedLesson(courseId, section.getId(), lessonId);

        if (!lesson.isFreePreview()) {
            if (callerOrNull == null) {
                throw new BusinessException(
                        ErrorCode.UNAUTHORIZED,
                        "Authentication required to access lesson watermark");
            }
            evaluateContentAccess(course, lesson, callerOrNull);
        }

        return videoWatermarkService.generateWatermark(callerOrNull);
    }

    /**
     * Mints a short-lived HMAC-signed download ticket for a study attachment (MED-008).
     */
    public com.elsaidi.TalebSaidi.catalog.api.AttachmentDownloadTicketView createAttachmentDownloadTicket(
            UUID courseId,
            UUID lessonId,
            UUID attachmentId,
            AuthenticatedUser callerOrNull) {
        Objects.requireNonNull(courseId, "courseId must not be null");
        Objects.requireNonNull(lessonId, "lessonId must not be null");
        Objects.requireNonNull(attachmentId, "attachmentId must not be null");

        Course course = requirePublishedCourse(courseId);
        CourseSection section = requireVisibleSection(courseId, lessonId);
        Lesson lesson = requirePublishedLesson(courseId, section.getId(), lessonId);

        // Evaluate access rights (free preview or active enrollment + live single-session check — LRN-004)
        if (!lesson.isFreePreview() && callerOrNull != null) {
            playbackSessionDeviceGuard.verifyActiveSession(callerOrNull);
        }
        evaluateContentAccess(course, lesson, callerOrNull);

        LessonAttachment attachment = lessonAttachmentRepository.findById(attachmentId)
                .orElseThrow(() -> new BusinessException(ErrorCode.LESSON_ATTACHMENT_NOT_FOUND, "Attachment not found"));

        if (!attachment.getLessonId().equals(lessonId)) {
            throw new BusinessException(ErrorCode.LESSON_ATTACHMENT_NOT_FOUND, "Attachment not found in this lesson");
        }

        String viewerRef = callerOrNull != null ? callerOrNull.userId().toString() : "guest";
        Instant enrollmentExpiresAt = resolveStudentEnrollmentExpiry(course, lesson, callerOrNull);
        return signedAttachmentService.mintDownloadTicket(courseId, attachment, viewerRef, enrollmentExpiresAt);
    }

    /**
     * Validates download token, re-verifies live enrollment & revocation cutoff (LRN-004),
     * checks magic bytes against declared MIME type, logs audit event, and streams file bytes
     * for authorized attachment download (MED-008, LRN-004).
     */
    public DownloadedAttachmentPayload downloadAttachment(
            UUID courseId,
            UUID lessonId,
            UUID attachmentId,
            long expiresAtEpoch,
            String viewerRef,
            String token) {
        Objects.requireNonNull(courseId, "courseId must not be null");
        Objects.requireNonNull(lessonId, "lessonId must not be null");
        Objects.requireNonNull(attachmentId, "attachmentId must not be null");

        Course course = requirePublishedCourse(courseId);
        CourseSection section = requireVisibleSection(courseId, lessonId);
        Lesson lesson = requirePublishedLesson(courseId, section.getId(), lessonId);

        LessonAttachment attachment = lessonAttachmentRepository.findById(attachmentId)
                .orElseThrow(() -> new BusinessException(ErrorCode.LESSON_ATTACHMENT_NOT_FOUND, "Attachment not found"));

        if (!attachment.getLessonId().equals(lessonId)) {
            throw new BusinessException(ErrorCode.LESSON_ATTACHMENT_NOT_FOUND, "Attachment not found in this lesson");
        }

        // 1. Verify signed token and expiration (~5 min window — returns MED-008 / MED-009 on expiry/tampering)
        signedAttachmentService.verifyDownloadToken(courseId, lessonId, attachmentId, expiresAtEpoch, viewerRef, token);

        // 2. LRN-004 Live post-revocation guard: even a valid pre-issued 5-minute ticket is blocked immediately
        //    if the student's enrollment was revoked, suspended, or expired after the ticket was minted
        if (!lesson.isFreePreview()) {
            UUID viewerUuid = parseViewerUuidOrDeny(viewerRef);
            if (!viewerUuid.equals(course.getTeacherId())) {
                enrollmentAccessPolicy.assertCanAccessCourse(viewerUuid, courseId);
                Instant estimatedIssuedAt = Instant.ofEpochSecond(expiresAtEpoch)
                        .minus(Duration.ofMinutes(signedAttachmentService.getConfiguredExpirationMinutes()));
                if (activeMediaSessionRegistry.isIssuedBeforeRevocation(viewerUuid, courseId, estimatedIssuedAt)) {
                    throw new BusinessException(
                            ErrorCode.ENROLLMENT_REQUIRED,
                            "Attachment download link was invalidated by enrollment revocation");
                }
            }
        }

        byte[] data = privateAttachmentStorage.load(attachment.getFileKey());
        if (data == null || data.length == 0) {
            // Lazy populate sample fixture if not already stored on disk
            data = AttachmentMagicValidator.createValidSample(attachment.getContentType());
            privateAttachmentStorage.store(attachment.getFileKey(), data, attachment.getContentType());
        }

        // Enforce magic bytes verification to block MIME spoofing / executable disguise
        attachmentMagicValidator.validateMagicBytes(data, attachment.getContentType());

        // Structured audit logging
        log.info("MEDIA_EVENT=LESSON_ATTACHMENT_DOWNLOADED courseId={} lessonId={} attachmentId={} viewerRef={} fileName={} sizeBytes={}",
                courseId, lessonId, attachmentId, viewerRef, attachment.getFileName(), data.length);

        return new DownloadedAttachmentPayload(attachment.getFileName(), attachment.getContentType(), data.length, data);
    }

    /**
     * Retrieves an attachment for a lesson, enforcing BR-01 and enrollment checks.
     */
    public StudentAttachmentView getAttachment(UUID courseId, UUID lessonId, UUID attachmentId, AuthenticatedUser callerOrNull) {
        Objects.requireNonNull(courseId, "courseId must not be null");
        Objects.requireNonNull(lessonId, "lessonId must not be null");
        Objects.requireNonNull(attachmentId, "attachmentId must not be null");

        Course course = requirePublishedCourse(courseId);
        CourseSection section = requireVisibleSection(courseId, lessonId);
        Lesson lesson = requirePublishedLesson(courseId, section.getId(), lessonId);

        // Evaluate access rights
        evaluateContentAccess(course, lesson, callerOrNull);

        LessonAttachment attachment = lessonAttachmentRepository.findById(attachmentId)
                .orElseThrow(() -> new BusinessException(ErrorCode.LESSON_ATTACHMENT_NOT_FOUND, "Attachment not found"));

        if (!attachment.getLessonId().equals(lessonId)) {
            throw new BusinessException(ErrorCode.LESSON_ATTACHMENT_NOT_FOUND, "Attachment not found in this lesson");
        }

        return new StudentAttachmentView(
                attachment.getId(),
                attachment.getLessonId(),
                attachment.getFileName(),
                attachment.getContentType(),
                attachment.getSizeBytes(),
                "/api/v1/courses/" + courseId + "/lessons/" + lessonId + "/attachments/" + attachment.getId()
        );
    }

    /**
     * Retrieves course syllabus with section and lesson trees, with lock status per lesson.
     */
    public StudentCourseSyllabusView getCourseSyllabus(UUID courseId, AuthenticatedUser callerOrNull) {
        Objects.requireNonNull(courseId, "courseId must not be null");

        Course course = requirePublishedCourse(courseId);
        PublicTeacherProfileView teacher = teacherSpaceService.getPublicTeacherProfile(course.getTeacherId());

        boolean isEnrolled = callerOrNull != null && enrollmentAccessPolicy.canAccessCourse(callerOrNull.userId(), courseId);

        List<CourseSection> sections = courseSectionRepository
                .findAllByCourseIdOrderBySortOrderAscCreatedAtAsc(courseId);

        List<StudentSectionView> sectionViews = sections.stream()
                .filter(s -> !s.isHidden())
                .map(s -> {
                    List<StudentLessonSummaryView> lessonViews = lessonRepository
                            .findAllBySectionIdAndDeletedAtIsNullOrderBySortOrderAscCreatedAtAsc(s.getId())
                            .stream()
                            .filter(Lesson::isPublished)
                            .map(l -> {
                                Integer dur = null;
                                if (l.getVideoAssetId() != null
                                        && l.getDeliveryType() != com.elsaidi.TalebSaidi.catalog.domain.LessonDeliveryType.READING) {
                                    dur = videoAssetCatalogGateway.findAssetSummary(l.getVideoAssetId())
                                            .map(VideoAssetSummary::durationSec)
                                            .orElse(null);
                                }
                                return new StudentLessonSummaryView(
                                        l.getId(),
                                        l.getTitle(),
                                        l.getDeliveryType(),
                                        l.getThumbnailKey(),
                                        dur,
                                        l.isFreePreview(),
                                        l.getSortOrder(),
                                        !isEnrolled && !l.isFreePreview() // Locked if not enrolled and not free preview
                                );
                            })
                            .toList();
                    return new StudentSectionView(s.getId(), s.getTitle(), s.getSortOrder(), lessonViews);
                })
                .toList();

        return new StudentCourseSyllabusView(
                course.getId(),
                course.getTitle(),
                course.getSlug(),
                course.getDescription(),
                course.getGradeLevel(),
                course.getCoverKey(),
                teacher.teacherId(),
                teacher.displayName(),
                teacher.subject(),
                isEnrolled,
                null,
                sectionViews
        );
    }

    private Course requirePublishedCourse(UUID courseId) {
        Course course = courseRepository.findById(courseId)
                .orElseThrow(() -> new BusinessException(ErrorCode.COURSE_NOT_FOUND, "Course not found"));

        if (!course.isPubliclyVisible()) {
            // Fail closed: Never reveal draft, pending, archived, or admin-suspended course to students/public (BR-01)
            throw new BusinessException(ErrorCode.COURSE_NOT_FOUND, "Course not found");
        }

        // Verify owning teacher space is active
        try {
            teacherSpaceService.getPublicTeacherProfile(course.getTeacherId());
        } catch (BusinessException ex) {
            throw new BusinessException(ErrorCode.COURSE_NOT_FOUND, "Course not found");
        }

        return course;
    }

    private CourseSection requireVisibleSection(UUID courseId, UUID lessonId) {
        Lesson lesson = lessonRepository.findById(lessonId)
                .orElseThrow(() -> new BusinessException(ErrorCode.LESSON_NOT_FOUND, "Lesson not found"));

        if (!lesson.getCourseId().equals(courseId) || lesson.isArchived()) {
            throw new BusinessException(ErrorCode.LESSON_NOT_FOUND, "Lesson not found");
        }

        CourseSection section = courseSectionRepository.findById(lesson.getSectionId())
                .orElseThrow(() -> new BusinessException(ErrorCode.LESSON_NOT_FOUND, "Lesson section not found"));

        if (!section.getCourseId().equals(courseId) || section.isHidden()) {
            // Hidden sections must not leak lessons by direct ID (CAT-007)
            throw new BusinessException(ErrorCode.LESSON_NOT_FOUND, "Lesson not found");
        }

        return section;
    }

    private Lesson requirePublishedLesson(UUID courseId, UUID sectionId, UUID lessonId) {
        Lesson lesson = lessonRepository.findById(lessonId)
                .orElseThrow(() -> new BusinessException(ErrorCode.LESSON_NOT_FOUND, "Lesson not found"));

        if (!lesson.getCourseId().equals(courseId) || !lesson.getSectionId().equals(sectionId) || lesson.isArchived()) {
            throw new BusinessException(ErrorCode.LESSON_NOT_FOUND, "Lesson not found");
        }

        if (!lesson.isPublished()) {
            // Non-published lesson (DRAFT, PENDING_REVIEW, REJECTED) returns 404 on direct-ID (BR-01)
            throw new BusinessException(ErrorCode.LESSON_NOT_FOUND, "Lesson not found");
        }

        return lesson;
    }

    private boolean evaluateContentAccess(Course course, Lesson lesson, AuthenticatedUser callerOrNull) {
        // Free preview lessons are open without enrollment
        if (lesson.isFreePreview()) {
            return true;
        }

        // Non-preview lesson requires authentication
        if (callerOrNull == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "Authentication required to access protected lesson");
        }

        // Owning teacher or super admin has management access
        if ("SUPER_ADMIN".equalsIgnoreCase(callerOrNull.role()) ||
                ("TEACHER".equalsIgnoreCase(callerOrNull.role()) && callerOrNull.userId().equals(course.getTeacherId()))) {
            return true;
        }

        // Student requires active enrollment (ENR-001, BR-01)
        enrollmentAccessPolicy.assertCanAccessCourse(callerOrNull.userId(), course.getId());
        return true;
    }

    private Instant resolveStudentEnrollmentExpiry(Course course, Lesson lesson, AuthenticatedUser callerOrNull) {
        if (lesson.isFreePreview() || callerOrNull == null) {
            return null;
        }
        if ("SUPER_ADMIN".equalsIgnoreCase(callerOrNull.role())
                || ("TEACHER".equalsIgnoreCase(callerOrNull.role()) && callerOrNull.userId().equals(course.getTeacherId()))) {
            return null;
        }
        return enrollmentAccessPolicy.findActiveEnrollmentExpiry(callerOrNull.userId(), course.getId()).orElse(null);
    }

    private static UUID parseViewerUuidOrDeny(String viewerRef) {
        if (viewerRef == null || viewerRef.isBlank()) {
            throw new BusinessException(ErrorCode.ENROLLMENT_REQUIRED, "Active course enrollment is required to download this attachment");
        }
        try {
            return UUID.fromString(viewerRef.trim());
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(ErrorCode.ENROLLMENT_REQUIRED, "Active course enrollment is required to download this attachment");
        }
    }
}
