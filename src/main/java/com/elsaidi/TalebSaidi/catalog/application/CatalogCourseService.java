package com.elsaidi.TalebSaidi.catalog.application;

import com.elsaidi.TalebSaidi.common.audit.AuditTrailPublisher;
import com.elsaidi.TalebSaidi.common.audit.ContentReviewTrailPublisher;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.common.security.StaffPermission;
import com.elsaidi.TalebSaidi.common.security.TeacherScope;
import com.elsaidi.TalebSaidi.common.security.TenantDatabaseSessionHelper;
import com.elsaidi.TalebSaidi.catalog.api.ContentWorkflowActionRequest;
import com.elsaidi.TalebSaidi.catalog.api.CourseView;
import com.elsaidi.TalebSaidi.catalog.api.CreateCourseRequest;
import com.elsaidi.TalebSaidi.catalog.api.UpdateCourseRequest;
import com.elsaidi.TalebSaidi.catalog.domain.ContentTransitionResult;
import com.elsaidi.TalebSaidi.catalog.domain.Course;
import com.elsaidi.TalebSaidi.catalog.domain.CourseGradeLevel;
import com.elsaidi.TalebSaidi.catalog.domain.CourseSlugGenerator;
import com.elsaidi.TalebSaidi.catalog.domain.CourseStatus;
import com.elsaidi.TalebSaidi.catalog.infrastructure.CourseRepository;
import com.elsaidi.TalebSaidi.teacherspace.api.TeacherProfileView;
import com.elsaidi.TalebSaidi.teacherspace.application.TeacherSpaceService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Tenant-isolated application service for managing {@link Course} aggregates (CAT-001).
 *
 * <p>Security & domain guarantees:
 * <ul>
 *   <li>All reads and writes derive {@code effectiveTeacherId} exclusively from {@link TeacherScope}.</li>
 *   <li>Authoring operations enforce {@link StaffPermission#CONTENT_WRITE} (live check).</li>
 *   <li>Archival/restoration is restricted to the owning {@code TEACHER} (BR-02).</li>
 *   <li>Cross-tenant resource lookups return {@code 404 COURSE_NOT_FOUND} (anti-IDOR).</li>
 * </ul></p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CatalogCourseService {

    private static final int MAX_PAGE_SIZE = 50;

    private final CourseRepository courseRepository;
    private final TeacherSpaceService teacherSpaceService;
    private final TeacherScope teacherScope;
    private final TenantDatabaseSessionHelper tenantDbSessionHelper;
    private final AuditTrailPublisher auditTrailPublisher;
    private final ContentReviewTrailPublisher contentReviewTrailPublisher;
    private final com.elsaidi.TalebSaidi.media.application.MediaImageStorageService mediaImageStorageService;

    @Transactional
    public CourseView createCourse(CreateCourseRequest request) {
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.CONTENT_WRITE);
        UUID actorUserId = teacherScope.currentAuthenticatedUser()
                .map(AuthenticatedUser::userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        TeacherProfileView teacherProfile = teacherSpaceService.getTeacherProfile(effectiveTeacherId);
        boolean slugGenerated = request.slug() == null || request.slug().isBlank();
        String normalizedSlug;
        if (slugGenerated) {
            normalizedSlug = CourseSlugGenerator.uniqueFromTitle(
                    request.title(),
                    candidate -> courseRepository.existsByTeacherIdAndSlug(effectiveTeacherId, candidate));
        } else {
            normalizedSlug = Course.normalizeAndValidateSlug(request.slug());
            if (courseRepository.existsByTeacherIdAndSlug(effectiveTeacherId, normalizedSlug)) {
                throw new BusinessException(ErrorCode.COURSE_SLUG_ALREADY_EXISTS,
                        "Course slug '" + normalizedSlug + "' is already used in your space");
            }
        }

        Course course = Course.createDraft(
                effectiveTeacherId,
                actorUserId,
                request.title(),
                normalizedSlug,
                request.description(),
                request.gradeLevel(),
                request.coverKey(),
                request.priceMinor(),
                request.currency()
        );

        try {
            Course saved = courseRepository.saveAndFlush(course);
            auditTrailPublisher.publish(
                    "COURSE_CREATED",
                    "COURSE",
                    saved.getId().toString(),
                    Map.of(
                            "teacherId", effectiveTeacherId.toString(),
                            "slug", saved.getSlug(),
                            "gradeLevel", saved.getGradeLevel().name()
                    )
            );
            log.info("Created draft course id={} teacherId={} slug={}", saved.getId(), effectiveTeacherId, saved.getSlug());
            return toView(saved, teacherProfile.subject());
        } catch (DataIntegrityViolationException ex) {
            throw new BusinessException(ErrorCode.COURSE_SLUG_ALREADY_EXISTS,
                    "Course slug '" + normalizedSlug + "' is already used in your space");
        }
    }

    @Transactional(readOnly = true)
    public Page<CourseView> listMyCourses(CourseStatus status, CourseGradeLevel gradeLevel, int page, int size) {
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.CONTENT_WRITE);
        String subject = teacherSpaceService.getTeacherProfile(effectiveTeacherId).subject();

        int boundedSize = Math.max(1, Math.min(size, MAX_PAGE_SIZE));
        int boundedPage = Math.max(0, page);
        Pageable pageable = PageRequest.of(boundedPage, boundedSize);

        return courseRepository.findScopedCourses(effectiveTeacherId, status, gradeLevel, pageable)
                .map(c -> toView(c, subject));
    }

    @Transactional(readOnly = true)
    public CourseView getCourse(UUID courseId) {
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.CONTENT_WRITE);
        String subject = teacherSpaceService.getTeacherProfile(effectiveTeacherId).subject();

        Course course = courseRepository.findByIdAndTeacherId(courseId, effectiveTeacherId)
                .orElseThrow(() -> new BusinessException(ErrorCode.COURSE_NOT_FOUND));
        return toView(course, subject);
    }

    @Transactional
    public CourseView updateCourse(UUID courseId, UpdateCourseRequest request) {
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.CONTENT_WRITE);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);
        String subject = teacherSpaceService.getTeacherProfile(effectiveTeacherId).subject();

        Course course = courseRepository.findByIdAndTeacherIdForUpdate(courseId, effectiveTeacherId)
                .orElseThrow(() -> new BusinessException(ErrorCode.COURSE_NOT_FOUND));

        if (request.version() != null && !request.version().equals(course.getVersion())) {
            throw new BusinessException(ErrorCode.CONCURRENCY_CONFLICT);
        }

        String normalizedSlug = null;
        if (request.slug() != null) {
            normalizedSlug = Course.normalizeAndValidateSlug(request.slug());
            if (courseRepository.existsByTeacherIdAndSlugAndIdNot(effectiveTeacherId, normalizedSlug, courseId)) {
                throw new BusinessException(ErrorCode.COURSE_SLUG_ALREADY_EXISTS,
                        "Course slug '" + normalizedSlug + "' is already used in your space");
            }
        }

        course.updateDraftDetails(
                request.title(),
                normalizedSlug,
                request.description(),
                request.gradeLevel(),
                request.coverKey(),
                request.priceMinor(),
                request.currency()
        );

        try {
            Course saved = courseRepository.saveAndFlush(course);
            auditTrailPublisher.publish(
                    "COURSE_UPDATED",
                    "COURSE",
                    saved.getId().toString(),
                    Map.of("teacherId", effectiveTeacherId.toString(), "slug", saved.getSlug())
            );
            return toView(saved, subject);
        } catch (DataIntegrityViolationException ex) {
            throw new BusinessException(ErrorCode.COURSE_SLUG_ALREADY_EXISTS);
        }
    }

    /**
     * Submits a DRAFT or REJECTED course for teacher owner review (TEACHER or MODERATOR with CONTENT_WRITE, CAT-006).
     */
    @Transactional
    public CourseView submitCourseForReview(UUID courseId, ContentWorkflowActionRequest request) {
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.CONTENT_WRITE);
        UUID actorUserId = requireAuthenticatedUser().userId();
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);
        String subject = teacherSpaceService.getTeacherProfile(effectiveTeacherId).subject();

        Course course = courseRepository.findByIdAndTeacherIdForUpdate(courseId, effectiveTeacherId)
                .orElseThrow(() -> new BusinessException(ErrorCode.COURSE_NOT_FOUND));
        String note = request != null ? request.note() : null;
        ContentTransitionResult transition = course.submitForReview(actorUserId, note, Instant.now());
        Course saved = courseRepository.saveAndFlush(course);
        recordCourseTransition(saved.getId(), effectiveTeacherId, transition);
        return toView(saved, subject);
    }

    /**
     * Approves a course in PENDING_REVIEW (TEACHER owner only, strictly separated from publish per CAT-006).
     */
    @Transactional
    public CourseView approveCourse(UUID courseId, ContentWorkflowActionRequest request) {
        UUID effectiveTeacherId = teacherScope.requireEffectiveTeacherId();
        AuthenticatedUser actor = requireAuthenticatedUser();
        boolean isOwner = isTeacherOwner(actor, effectiveTeacherId);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);
        String subject = teacherSpaceService.getTeacherProfile(effectiveTeacherId).subject();

        Course course = courseRepository.findByIdAndTeacherIdForUpdate(courseId, effectiveTeacherId)
                .orElseThrow(() -> new BusinessException(ErrorCode.COURSE_NOT_FOUND));
        String note = request != null ? request.note() : null;
        ContentTransitionResult transition = course.approve(actor.userId(), isOwner, note, Instant.now());
        Course saved = courseRepository.saveAndFlush(course);
        recordCourseTransition(saved.getId(), effectiveTeacherId, transition);
        return toView(saved, subject);
    }

    /**
     * Rejects a course in PENDING_REVIEW back to REJECTED with a mandatory review note (TEACHER owner only, CAT-006).
     */
    @Transactional
    public CourseView rejectCourse(UUID courseId, ContentWorkflowActionRequest request) {
        UUID effectiveTeacherId = teacherScope.requireEffectiveTeacherId();
        AuthenticatedUser actor = requireAuthenticatedUser();
        boolean isOwner = isTeacherOwner(actor, effectiveTeacherId);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);
        String subject = teacherSpaceService.getTeacherProfile(effectiveTeacherId).subject();

        Course course = courseRepository.findByIdAndTeacherIdForUpdate(courseId, effectiveTeacherId)
                .orElseThrow(() -> new BusinessException(ErrorCode.COURSE_NOT_FOUND));
        String note = request != null ? request.note() : null;
        ContentTransitionResult transition = course.reject(actor.userId(), isOwner, note, Instant.now());
        Course saved = courseRepository.saveAndFlush(course);
        recordCourseTransition(saved.getId(), effectiveTeacherId, transition);
        return toView(saved, subject);
    }

    /**
     * Publishes an APPROVED course (TEACHER owner only, strictly separated from approve per CAT-006).
     */
    @Transactional
    public CourseView publishCourse(UUID courseId) {
        UUID effectiveTeacherId = teacherScope.requireEffectiveTeacherId();
        AuthenticatedUser actor = requireAuthenticatedUser();
        boolean isOwner = isTeacherOwner(actor, effectiveTeacherId);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);
        String subject = teacherSpaceService.getTeacherProfile(effectiveTeacherId).subject();

        Course course = courseRepository.findByIdAndTeacherIdForUpdate(courseId, effectiveTeacherId)
                .orElseThrow(() -> new BusinessException(ErrorCode.COURSE_NOT_FOUND));
        ContentTransitionResult transition = course.publish(actor.userId(), isOwner, Instant.now());
        Course saved = courseRepository.saveAndFlush(course);
        recordCourseTransition(saved.getId(), effectiveTeacherId, transition);
        return toView(saved, subject);
    }

    /**
     * Teacher-owner single-action direct publish from DRAFT/REJECTED/PENDING_REVIEW/APPROVED
     * while preserving every historical review and audit transition (Wave 04 — ISS-11.2, BR-02).
     */
    @Transactional
    public CourseView directPublishCourse(UUID courseId, ContentWorkflowActionRequest request) {
        UUID effectiveTeacherId = teacherScope.requireEffectiveTeacherId();
        AuthenticatedUser actor = requireAuthenticatedUser();
        boolean isOwner = isTeacherOwner(actor, effectiveTeacherId);
        if (!isOwner) {
            throw new BusinessException(ErrorCode.MODERATOR_CANNOT_PUBLISH, "Only the owning TEACHER can direct-publish a course (BR-02)");
        }
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);
        String subject = teacherSpaceService.getTeacherProfile(effectiveTeacherId).subject();

        Course course = courseRepository.findByIdAndTeacherIdForUpdate(courseId, effectiveTeacherId)
                .orElseThrow(() -> new BusinessException(ErrorCode.COURSE_NOT_FOUND));
        if (course.isAdminSuspended()) {
            throw new BusinessException(
                    ErrorCode.COURSE_ADMIN_SUSPENDED,
                    "Course is emergency-suspended by platform administration and cannot be published by the teacher");
        }

        String note = (request != null && request.note() != null && !request.note().isBlank())
                ? request.note().trim()
                : "اعتماد ونشر مباشر بواسطة الأستاذ المالك";
        Instant now = Instant.now();

        if (course.getStatus() == com.elsaidi.TalebSaidi.catalog.domain.CourseStatus.DRAFT
                || course.getStatus() == com.elsaidi.TalebSaidi.catalog.domain.CourseStatus.REJECTED) {
            ContentTransitionResult tSubmit = course.submitForReview(actor.userId(), note, now);
            recordCourseTransition(course.getId(), effectiveTeacherId, tSubmit);
        }
        if (course.getStatus() == com.elsaidi.TalebSaidi.catalog.domain.CourseStatus.PENDING_REVIEW) {
            ContentTransitionResult tApprove = course.approve(actor.userId(), true, note, now);
            recordCourseTransition(course.getId(), effectiveTeacherId, tApprove);
        }
        if (course.getStatus() == com.elsaidi.TalebSaidi.catalog.domain.CourseStatus.APPROVED) {
            ContentTransitionResult tPublish = course.publish(actor.userId(), true, now);
            Course saved = courseRepository.saveAndFlush(course);
            recordCourseTransition(saved.getId(), effectiveTeacherId, tPublish);
            return toView(saved, subject);
        }
        if (course.getStatus() == com.elsaidi.TalebSaidi.catalog.domain.CourseStatus.PUBLISHED) {
            return toView(course, subject);
        }
        throw new BusinessException(ErrorCode.COURSE_STATE_INVALID, "Cannot direct-publish course in status " + course.getStatus());
    }

    @Transactional
    public CourseView uploadCourseCover(UUID courseId, byte[] rawBytes, String declaredContentType) {
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.CONTENT_WRITE);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);
        String subject = teacherSpaceService.getTeacherProfile(effectiveTeacherId).subject();

        Course course = courseRepository.findByIdAndTeacherIdForUpdate(courseId, effectiveTeacherId)
                .orElseThrow(() -> new BusinessException(ErrorCode.COURSE_NOT_FOUND));

        String previousKey = course.getCoverKey();
        com.elsaidi.TalebSaidi.media.application.MediaImageStorageService.StoredImageInfo stored =
                mediaImageStorageService.storePublicImage(
                        com.elsaidi.TalebSaidi.media.application.MediaImageStorageService.PublicImageCategory.COURSE_COVERS,
                        course.getId(),
                        rawBytes,
                        declaredContentType
                );
        course.updateCoverKey(stored.storageKey());
        Course saved = courseRepository.saveAndFlush(course);
        if (previousKey != null && !previousKey.equals(stored.storageKey())) {
            mediaImageStorageService.deleteByKeyIfExists(previousKey);
        }

        auditTrailPublisher.publish(
                "COURSE_COVER_UPDATED",
                "COURSE",
                saved.getId().toString(),
                Map.of("teacherId", effectiveTeacherId.toString(), "sizeBytes", stored.sizeBytes())
        );
        return toView(saved, subject);
    }

    /**
     * Soft-hides/archives a course (owner TEACHER only, BR-13).
     */
    @Transactional
    public CourseView archiveCourse(UUID courseId) {
        UUID effectiveTeacherId = teacherScope.requireEffectiveTeacherId();
        AuthenticatedUser actor = requireAuthenticatedUser();
        boolean isOwner = isTeacherOwner(actor, effectiveTeacherId);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);
        String subject = teacherSpaceService.getTeacherProfile(effectiveTeacherId).subject();

        Course course = courseRepository.findByIdAndTeacherIdForUpdate(courseId, effectiveTeacherId)
                .orElseThrow(() -> new BusinessException(ErrorCode.COURSE_NOT_FOUND));
        ContentTransitionResult transition = course.archive(actor.userId(), isOwner, null, Instant.now());
        Course saved = courseRepository.saveAndFlush(course);
        recordCourseTransition(saved.getId(), effectiveTeacherId, transition);
        return toView(saved, subject);
    }

    /**
     * Restores an archived course to DRAFT (owner TEACHER only, requires re-approval before publish).
     */
    @Transactional
    public CourseView restoreCourseToDraft(UUID courseId) {
        UUID effectiveTeacherId = teacherScope.requireEffectiveTeacherId();
        AuthenticatedUser actor = requireAuthenticatedUser();
        boolean isOwner = isTeacherOwner(actor, effectiveTeacherId);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);
        String subject = teacherSpaceService.getTeacherProfile(effectiveTeacherId).subject();

        Course course = courseRepository.findByIdAndTeacherIdForUpdate(courseId, effectiveTeacherId)
                .orElseThrow(() -> new BusinessException(ErrorCode.COURSE_NOT_FOUND));
        ContentTransitionResult transition = course.restoreToDraft(actor.userId(), isOwner, null, Instant.now());
        Course saved = courseRepository.saveAndFlush(course);
        recordCourseTransition(saved.getId(), effectiveTeacherId, transition);
        return toView(saved, subject);
    }

    private void recordCourseTransition(UUID courseId, UUID teacherId, ContentTransitionResult transition) {
        contentReviewTrailPublisher.publish(
                "COURSE",
                courseId,
                transition.action().name(),
                transition.actorId(),
                transition.note(),
                transition.occurredAt()
        );
        auditTrailPublisher.publish(
                "COURSE_" + transition.action().auditEventSuffix(),
                "COURSE",
                courseId.toString(),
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

    private CourseView toView(Course c, String subject) {
        return new CourseView(
                c.getId(),
                c.getTeacherId(),
                subject,
                c.getTitle(),
                c.getSlug(),
                c.getDescription(),
                c.getGradeLevel(),
                c.getCoverKey(),
                c.getPriceMinor(),
                c.getCurrency(),
                c.getStatus(),
                c.getCreatedBy(),
                c.getApprovedBy(),
                c.getReviewNote(),
                c.getPublishedAt(),
                c.getCreatedAt(),
                c.getUpdatedAt(),
                c.getVersion()
        );
    }
}
