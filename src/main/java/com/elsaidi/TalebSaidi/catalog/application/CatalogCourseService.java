package com.elsaidi.TalebSaidi.catalog.application;

import com.elsaidi.TalebSaidi.common.audit.AuditTrailPublisher;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.common.security.StaffPermission;
import com.elsaidi.TalebSaidi.common.security.TeacherScope;
import com.elsaidi.TalebSaidi.common.security.TenantDatabaseSessionHelper;
import com.elsaidi.TalebSaidi.catalog.api.CourseView;
import com.elsaidi.TalebSaidi.catalog.api.CreateCourseRequest;
import com.elsaidi.TalebSaidi.catalog.api.UpdateCourseRequest;
import com.elsaidi.TalebSaidi.catalog.domain.Course;
import com.elsaidi.TalebSaidi.catalog.domain.CourseGradeLevel;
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

    @Transactional
    public CourseView createCourse(CreateCourseRequest request) {
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.CONTENT_WRITE);
        UUID actorUserId = teacherScope.currentAuthenticatedUser()
                .map(AuthenticatedUser::userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        TeacherProfileView teacherProfile = teacherSpaceService.getTeacherProfile(effectiveTeacherId);
        String normalizedSlug = Course.normalizeAndValidateSlug(request.slug());
        if (courseRepository.existsByTeacherIdAndSlug(effectiveTeacherId, normalizedSlug)) {
            throw new BusinessException(ErrorCode.COURSE_SLUG_ALREADY_EXISTS,
                    "Course slug '" + normalizedSlug + "' is already used in your space");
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
     * Soft-hides/archives a course (owner TEACHER only, BR-13).
     */
    @Transactional
    public CourseView archiveCourse(UUID courseId) {
        UUID effectiveTeacherId = teacherScope.requireEffectiveTeacherId();
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);
        String subject = teacherSpaceService.getTeacherProfile(effectiveTeacherId).subject();

        Course course = courseRepository.findByIdAndTeacherIdForUpdate(courseId, effectiveTeacherId)
                .orElseThrow(() -> new BusinessException(ErrorCode.COURSE_NOT_FOUND));
        course.archive();
        Course saved = courseRepository.saveAndFlush(course);

        auditTrailPublisher.publish(
                "COURSE_ARCHIVED",
                "COURSE",
                saved.getId().toString(),
                Map.of("teacherId", effectiveTeacherId.toString())
        );
        return toView(saved, subject);
    }

    /**
     * Restores an archived course to DRAFT (owner TEACHER only, requires re-approval before publish).
     */
    @Transactional
    public CourseView restoreCourseToDraft(UUID courseId) {
        UUID effectiveTeacherId = teacherScope.requireEffectiveTeacherId();
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);
        String subject = teacherSpaceService.getTeacherProfile(effectiveTeacherId).subject();

        Course course = courseRepository.findByIdAndTeacherIdForUpdate(courseId, effectiveTeacherId)
                .orElseThrow(() -> new BusinessException(ErrorCode.COURSE_NOT_FOUND));
        course.restoreToDraft();
        Course saved = courseRepository.saveAndFlush(course);

        auditTrailPublisher.publish(
                "COURSE_RESTORED_TO_DRAFT",
                "COURSE",
                saved.getId().toString(),
                Map.of("teacherId", effectiveTeacherId.toString())
        );
        return toView(saved, subject);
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
