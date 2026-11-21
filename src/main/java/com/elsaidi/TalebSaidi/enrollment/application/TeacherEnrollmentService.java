package com.elsaidi.TalebSaidi.enrollment.application;

import com.elsaidi.TalebSaidi.catalog.application.CourseCatalogGateway;
import com.elsaidi.TalebSaidi.catalog.application.CourseSummaryDto;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.common.security.StaffPermission;
import com.elsaidi.TalebSaidi.common.security.TeacherScope;
import com.elsaidi.TalebSaidi.enrollment.api.ManualEnrollRequest;
import com.elsaidi.TalebSaidi.enrollment.api.TeacherCourseEnrollmentView;
import com.elsaidi.TalebSaidi.enrollment.domain.Enrollment;
import com.elsaidi.TalebSaidi.enrollment.domain.EnrollmentSource;
import com.elsaidi.TalebSaidi.enrollment.infrastructure.EnrollmentRepository;
import com.elsaidi.TalebSaidi.identity.api.UserSummaryView;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Teacher-scoped enrollment management service enforcing strict multi-tenant boundary checks (ENR-001, TEN-003).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TeacherEnrollmentService {

    private final EnrollmentRepository enrollmentRepository;
    private final CourseCatalogGateway courseCatalogGateway;
    private final UserLifecycleService userLifecycleService;
    private final TeacherScope teacherScope;

    /**
     * Lists enrolled students for a course within the teacher's authorized space.
     */
    @Transactional(readOnly = true)
    public Page<TeacherCourseEnrollmentView> getCourseEnrollments(UUID courseId, Pageable pageable) {
        CourseSummaryDto course = requireCourseInTeacherSpace(courseId, StaffPermission.STUDENTS_VIEW);

        Page<Enrollment> page = enrollmentRepository.findAllByCourseIdOrderByCreatedAtDesc(courseId, pageable);
        if (page.isEmpty()) {
            return new PageImpl<>(List.of(), pageable, 0);
        }

        Set<UUID> studentIds = page.getContent().stream().map(Enrollment::getStudentId).collect(Collectors.toSet());
        Map<UUID, UserSummaryView> studentSummaries = userLifecycleService.getSummariesByIds(studentIds);

        Instant now = Instant.now();
        List<TeacherCourseEnrollmentView> views = page.getContent().stream().map(e -> {
            UserSummaryView student = studentSummaries.get(e.getStudentId());
            return new TeacherCourseEnrollmentView(
                    e.getId(),
                    e.getStudentId(),
                    student != null ? student.fullName() : "Unknown Student",
                    student != null ? student.maskedPhone() : "",
                    e.getCourseId(),
                    e.getSource(),
                    e.getStatus(),
                    e.getStartsAt(),
                    e.getExpiresAt(),
                    e.isActive(now),
                    e.getCreatedAt()
            );
        }).toList();

        return new PageImpl<>(views, pageable, page.getTotalElements());
    }

    /**
     * Manually enrolls a student in a course (e.g. offline subscription).
     */
    @Transactional
    public TeacherCourseEnrollmentView manualEnroll(UUID courseId, ManualEnrollRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        CourseSummaryDto course = requireCourseInTeacherSpace(courseId, StaffPermission.STUDENTS_VIEW);

        // Verify student exists
        var studentAccount = userLifecycleService.getById(request.studentId());

        if (enrollmentRepository.existsByStudentIdAndCourseId(request.studentId(), courseId)) {
            throw new BusinessException(ErrorCode.CONCURRENCY_CONFLICT, "Student is already enrolled in this course");
        }

        Enrollment enrollment = Enrollment.create(
                request.studentId(),
                courseId,
                EnrollmentSource.MANUAL,
                request.startsAt() != null ? request.startsAt() : Instant.now(),
                request.expiresAt()
        );

        Enrollment saved = enrollmentRepository.saveAndFlush(enrollment);
        Instant now = Instant.now();

        return new TeacherCourseEnrollmentView(
                saved.getId(),
                saved.getStudentId(),
                studentAccount.fullName(),
                studentAccount.phone(),
                saved.getCourseId(),
                saved.getSource(),
                saved.getStatus(),
                saved.getStartsAt(),
                saved.getExpiresAt(),
                saved.isActive(now),
                saved.getCreatedAt()
        );
    }

    /**
     * Suspends a student's enrollment in a course (BR-13).
     */
    @Transactional
    public TeacherCourseEnrollmentView suspendEnrollment(UUID courseId, UUID studentId) {
        CourseSummaryDto course = requireCourseInTeacherSpace(courseId, StaffPermission.STUDENTS_VIEW);

        Enrollment enrollment = enrollmentRepository.findByStudentIdAndCourseId(studentId, courseId)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Enrollment not found"));

        enrollment.suspend();
        Enrollment saved = enrollmentRepository.saveAndFlush(enrollment);

        var studentAccount = userLifecycleService.getById(studentId);
        Instant now = Instant.now();

        return new TeacherCourseEnrollmentView(
                saved.getId(),
                saved.getStudentId(),
                studentAccount.fullName(),
                studentAccount.phone(),
                saved.getCourseId(),
                saved.getSource(),
                saved.getStatus(),
                saved.getStartsAt(),
                saved.getExpiresAt(),
                saved.isActive(now),
                saved.getCreatedAt()
        );
    }

    /**
     * Reactivates a suspended enrollment.
     */
    @Transactional
    public TeacherCourseEnrollmentView reactivateEnrollment(UUID courseId, UUID studentId) {
        CourseSummaryDto course = requireCourseInTeacherSpace(courseId, StaffPermission.STUDENTS_VIEW);

        Enrollment enrollment = enrollmentRepository.findByStudentIdAndCourseId(studentId, courseId)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Enrollment not found"));

        enrollment.reactivate();
        Enrollment saved = enrollmentRepository.saveAndFlush(enrollment);

        var studentAccount = userLifecycleService.getById(studentId);
        Instant now = Instant.now();

        return new TeacherCourseEnrollmentView(
                saved.getId(),
                saved.getStudentId(),
                studentAccount.fullName(),
                studentAccount.phone(),
                saved.getCourseId(),
                saved.getSource(),
                saved.getStatus(),
                saved.getStartsAt(),
                saved.getExpiresAt(),
                saved.isActive(now),
                saved.getCreatedAt()
        );
    }

    private CourseSummaryDto requireCourseInTeacherSpace(UUID courseId, StaffPermission requiredPermission) {
        CourseSummaryDto course = courseCatalogGateway.findCourseSummary(courseId)
                .orElseThrow(() -> new BusinessException(ErrorCode.COURSE_NOT_FOUND, "Course not found"));

        AuthenticatedUser actor = teacherScope.currentAuthenticatedUser()
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));

        if (!teacherScope.canManage(course.teacherId(), requiredPermission.name())) {
            throw new BusinessException(ErrorCode.TENANT_ACCESS_DENIED, "Access denied to other teacher's course enrollments");
        }

        return course;
    }
}
