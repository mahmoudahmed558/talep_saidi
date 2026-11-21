package com.elsaidi.TalebSaidi.enrollment.application;

import com.elsaidi.TalebSaidi.catalog.application.CourseCatalogGateway;
import com.elsaidi.TalebSaidi.catalog.application.CourseSummaryDto;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.enrollment.api.StudentEnrollmentView;
import com.elsaidi.TalebSaidi.enrollment.domain.Enrollment;
import com.elsaidi.TalebSaidi.enrollment.infrastructure.EnrollmentRepository;
import com.elsaidi.TalebSaidi.teacherspace.api.PublicTeacherProfileView;
import com.elsaidi.TalebSaidi.teacherspace.application.TeacherSpaceService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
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
 * Application service managing student's course enrollment listings and views (ENR-001).
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class StudentEnrollmentService {

    private final EnrollmentRepository enrollmentRepository;
    private final CourseCatalogGateway courseCatalogGateway;
    private final TeacherSpaceService teacherSpaceService;

    /**
     * Lists all enrollments for the given student enriched with course and teacher information.
     */
    public List<StudentEnrollmentView> getMyEnrollments(UUID studentId) {
        Objects.requireNonNull(studentId, "studentId must not be null");

        List<Enrollment> enrollments = enrollmentRepository.findAllByStudentIdOrderByCreatedAtDesc(studentId);
        if (enrollments.isEmpty()) {
            return List.of();
        }

        Set<UUID> courseIds = enrollments.stream().map(Enrollment::getCourseId).collect(Collectors.toSet());
        Map<UUID, CourseSummaryDto> courseMap = courseCatalogGateway.findCoursesSummary(courseIds);

        Set<UUID> teacherIds = courseMap.values().stream()
                .map(CourseSummaryDto::teacherId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<UUID, PublicTeacherProfileView> teacherProfiles = teacherSpaceService.getActiveTeacherProfiles(teacherIds);

        Instant now = Instant.now();
        return enrollments.stream().map(enrollment -> {
            CourseSummaryDto course = courseMap.get(enrollment.getCourseId());
            PublicTeacherProfileView teacher = course != null ? teacherProfiles.get(course.teacherId()) : null;

            return new StudentEnrollmentView(
                    enrollment.getId(),
                    enrollment.getCourseId(),
                    course != null ? course.title() : "Unknown Course",
                    course != null ? course.slug() : "",
                    course != null ? course.coverKey() : null,
                    course != null ? course.gradeLevel() : null,
                    course != null ? course.teacherId() : null,
                    teacher != null ? teacher.displayName() : "",
                    enrollment.getSource(),
                    enrollment.getStatus(),
                    enrollment.getStartsAt(),
                    enrollment.getExpiresAt(),
                    enrollment.isActive(now),
                    enrollment.getCreatedAt()
            );
        }).toList();
    }

    /**
     * Gets a single enrollment for a specific course.
     */
    public StudentEnrollmentView getMyEnrollmentForCourse(UUID studentId, UUID courseId) {
        Objects.requireNonNull(studentId, "studentId must not be null");
        Objects.requireNonNull(courseId, "courseId must not be null");

        Enrollment enrollment = enrollmentRepository.findByStudentIdAndCourseId(studentId, courseId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ENROLLMENT_REQUIRED, "Not enrolled in this course"));

        CourseSummaryDto course = courseCatalogGateway.findCourseSummary(courseId).orElse(null);
        PublicTeacherProfileView teacher = course != null && course.teacherId() != null
                ? teacherSpaceService.getActiveTeacherProfiles(Set.of(course.teacherId())).get(course.teacherId())
                : null;

        Instant now = Instant.now();
        return new StudentEnrollmentView(
                enrollment.getId(),
                enrollment.getCourseId(),
                course != null ? course.title() : "Unknown Course",
                course != null ? course.slug() : "",
                course != null ? course.coverKey() : null,
                course != null ? course.gradeLevel() : null,
                course != null ? course.teacherId() : null,
                teacher != null ? teacher.displayName() : "",
                enrollment.getSource(),
                enrollment.getStatus(),
                enrollment.getStartsAt(),
                enrollment.getExpiresAt(),
                enrollment.isActive(now),
                enrollment.getCreatedAt()
        );
    }
}
