package com.elsaidi.TalebSaidi.catalog.application;

import com.elsaidi.TalebSaidi.catalog.api.PublicCourseDetailView;
import com.elsaidi.TalebSaidi.catalog.api.PublicCourseSummaryView;
import com.elsaidi.TalebSaidi.catalog.api.PublicLearningPathDetailView;
import com.elsaidi.TalebSaidi.catalog.api.PublicLearningPathSummaryView;
import com.elsaidi.TalebSaidi.catalog.api.PublicLessonSummaryView;
import com.elsaidi.TalebSaidi.catalog.api.PublicSectionView;
import com.elsaidi.TalebSaidi.catalog.domain.Course;
import com.elsaidi.TalebSaidi.catalog.domain.CourseGradeLevel;
import com.elsaidi.TalebSaidi.catalog.domain.CourseSection;
import com.elsaidi.TalebSaidi.catalog.domain.CourseStatus;
import com.elsaidi.TalebSaidi.catalog.domain.LearningPath;
import com.elsaidi.TalebSaidi.catalog.domain.LearningPathCourse;
import com.elsaidi.TalebSaidi.catalog.domain.Lesson;
import com.elsaidi.TalebSaidi.catalog.infrastructure.CourseRepository;
import com.elsaidi.TalebSaidi.catalog.infrastructure.CourseSectionRepository;
import com.elsaidi.TalebSaidi.catalog.infrastructure.LearningPathCourseRepository;
import com.elsaidi.TalebSaidi.catalog.infrastructure.LearningPathRepository;
import com.elsaidi.TalebSaidi.catalog.infrastructure.LessonRepository;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.teacherspace.api.PublicTeacherProfileView;
import com.elsaidi.TalebSaidi.teacherspace.application.TeacherSpaceService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Public catalog storefront service exposing published courses and learning paths (CAT-004, CAT-005, PRD-004).
 * Strictly filters out DRAFT, REJECTED, ARCHIVED content and hidden sections.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CatalogPublicService {

    private static final int MAX_PAGE_SIZE = 50;

    private final CourseRepository courseRepository;
    private final CourseSectionRepository courseSectionRepository;
    private final LessonRepository lessonRepository;
    private final LearningPathRepository learningPathRepository;
    private final LearningPathCourseRepository learningPathCourseRepository;
    private final TeacherSpaceService teacherSpaceService;

    /**
     * Public course catalog search & filter endpoint (CAT-005).
     * Filters: gradeLevel, subject, teacherId, query.
     * Guarantees: only CourseStatus.PUBLISHED and active teacher spaces are returned.
     */
    public Page<PublicCourseSummaryView> searchCourses(
            CourseGradeLevel gradeLevel,
            String subject,
            UUID teacherId,
            String query,
            int page,
            int size,
            String sortBy,
            String sortDir) {

        int boundedSize = Math.max(1, Math.min(size, MAX_PAGE_SIZE));
        int boundedPage = Math.max(0, page);
        Sort sort = resolveSort(sortBy, sortDir);
        Pageable pageable = PageRequest.of(boundedPage, boundedSize, sort);

        // Resolve active teachers matching subject filter
        List<UUID> activeTeacherIds;
        if (subject != null && !subject.isBlank()) {
            activeTeacherIds = teacherSpaceService.findActiveTeacherIdsBySubject(subject.trim());
        } else {
            activeTeacherIds = teacherSpaceService.findAllActiveTeacherIds();
        }

        if (activeTeacherIds.isEmpty()) {
            return new PageImpl<>(List.of(), pageable, 0);
        }

        if (teacherId != null && !activeTeacherIds.contains(teacherId)) {
            // Teacher is suspended or does not match subject filter
            return new PageImpl<>(List.of(), pageable, 0);
        }

        String trimmedQuery = (query != null && !query.isBlank()) ? query.trim() : null;
        Page<Course> coursePage;
        if (trimmedQuery != null) {
            coursePage = courseRepository.findPublicCoursesWithQuery(
                    gradeLevel,
                    teacherId,
                    activeTeacherIds,
                    trimmedQuery,
                    pageable
            );
        } else {
            coursePage = courseRepository.findPublicCourses(
                    gradeLevel,
                    teacherId,
                    activeTeacherIds,
                    pageable
            );
        }

        if (coursePage.isEmpty()) {
            return coursePage.map(c -> null);
        }

        Set<UUID> teacherIdsOnPage = coursePage.getContent().stream()
                .map(Course::getTeacherId)
                .collect(Collectors.toSet());
        Map<UUID, PublicTeacherProfileView> teacherProfiles = teacherSpaceService.getActiveTeacherProfiles(teacherIdsOnPage);

        return coursePage.map(course -> {
            PublicTeacherProfileView teacher = teacherProfiles.get(course.getTeacherId());
            return toCourseSummaryView(course, teacher);
        });
    }

    /**
     * Public course details with visible syllabus/sections (CAT-005: "لا تظهر DRAFT/hidden").
     */
    public PublicCourseDetailView getCourseDetails(UUID courseId) {
        Course course = courseRepository.findByIdAndStatusAndAdminSuspendedAtIsNull(courseId, CourseStatus.PUBLISHED)
                .orElseThrow(() -> new BusinessException(ErrorCode.COURSE_NOT_FOUND, "Published course not found"));

        PublicTeacherProfileView teacher = teacherSpaceService.getPublicTeacherProfile(course.getTeacherId());

        List<CourseSection> sections = courseSectionRepository
                .findAllByCourseIdOrderBySortOrderAscCreatedAtAsc(courseId);

        // Filter out hidden sections per CAT-005 and CAT-002, and populate strictly published lessons (CAT-007, BR-01)
        List<PublicSectionView> visibleSections = sections.stream()
                .filter(s -> !s.isHidden())
                .map(s -> {
                    List<PublicLessonSummaryView> lessonViews = lessonRepository
                            .findAllBySectionIdAndDeletedAtIsNullOrderBySortOrderAscCreatedAtAsc(s.getId())
                            .stream()
                            .filter(Lesson::isPublished)
                            .map(l -> new PublicLessonSummaryView(
                                    l.getId(),
                                    l.getTitle(),
                                    null,
                                    l.isFreePreview(),
                                    l.getSortOrder()
                            ))
                            .toList();
                    return new PublicSectionView(s.getId(), s.getTitle(), s.getSortOrder(), lessonViews);
                })
                .toList();

        return new PublicCourseDetailView(
                course.getId(),
                course.getTitle(),
                course.getSlug(),
                course.getDescription(),
                course.getGradeLevel(),
                course.getCoverKey(),
                course.getPriceMinor(),
                course.getCurrency(),
                formatPrice(course.getPriceMinor(), course.getCurrency()),
                course.getPublishedAt(),
                teacher.teacherId(),
                teacher.displayName(),
                teacher.slug(),
                teacher.subject(),
                teacher.bio(),
                visibleSections
        );
    }

    /**
     * Public list of published learning paths (CAT-004: "العرض العام").
     */
    public Page<PublicLearningPathSummaryView> searchLearningPaths(UUID teacherId, int page, int size) {
        int boundedSize = Math.max(1, Math.min(size, MAX_PAGE_SIZE));
        int boundedPage = Math.max(0, page);
        Pageable pageable = PageRequest.of(boundedPage, boundedSize, Sort.by(Sort.Direction.DESC, "createdAt"));

        List<UUID> activeTeacherIds = teacherSpaceService.findAllActiveTeacherIds();
        if (activeTeacherIds.isEmpty()) {
            return new PageImpl<>(List.of(), pageable, 0);
        }

        if (teacherId != null && !activeTeacherIds.contains(teacherId)) {
            return new PageImpl<>(List.of(), pageable, 0);
        }

        Page<LearningPath> pathPage = learningPathRepository.findPublicPublishedPaths(
                teacherId,
                activeTeacherIds,
                pageable
        );

        if (pathPage.isEmpty()) {
            return pathPage.map(p -> null);
        }

        Set<UUID> teacherIds = pathPage.getContent().stream()
                .map(LearningPath::getTeacherId)
                .collect(Collectors.toSet());
        Map<UUID, PublicTeacherProfileView> teacherProfiles = teacherSpaceService.getActiveTeacherProfiles(teacherIds);

        return pathPage.map(path -> {
            PublicTeacherProfileView teacher = teacherProfiles.get(path.getTeacherId());
            int coursesCount = learningPathCourseRepository.countByIdPathId(path.getId());
            return new PublicLearningPathSummaryView(
                    path.getId(),
                    path.getTitle(),
                    path.getDescription(),
                    path.getTeacherId(),
                    teacher != null ? teacher.displayName() : "",
                    teacher != null ? teacher.slug() : "",
                    teacher != null ? teacher.subject() : "",
                    coursesCount,
                    path.getCreatedAt()
            );
        });
    }

    /**
     * Public details of a published learning path including ordered published courses (CAT-004: "المسار يعرض التسلسل الصحيح").
     */
    public PublicLearningPathDetailView getLearningPathDetails(UUID pathId) {
        LearningPath path = learningPathRepository.findByIdAndStatus(pathId, CourseStatus.PUBLISHED)
                .orElseThrow(() -> new BusinessException(ErrorCode.LEARNING_PATH_NOT_FOUND, "Published learning path not found"));

        PublicTeacherProfileView teacher = teacherSpaceService.getPublicTeacherProfile(path.getTeacherId());

        List<LearningPathCourse> assignments = learningPathCourseRepository
                .findAllByPathIdOrderBySortOrderAsc(pathId);

        List<PublicCourseSummaryView> courseViews = new ArrayList<>();
        if (!assignments.isEmpty()) {
            List<UUID> courseIds = assignments.stream().map(LearningPathCourse::getCourseId).toList();
            Map<UUID, Course> courseMap = courseRepository.findAllById(courseIds).stream()
                    .collect(Collectors.toMap(Course::getId, Function.identity()));

            for (LearningPathCourse item : assignments) {
                Course course = courseMap.get(item.getCourseId());
                // Strictly published courses only per CAT-004/CAT-005 DoD
                if (course != null && course.isPublished()) {
                    courseViews.add(toCourseSummaryView(course, teacher));
                }
            }
        }

        return new PublicLearningPathDetailView(
                path.getId(),
                path.getTitle(),
                path.getDescription(),
                teacher.teacherId(),
                teacher.displayName(),
                teacher.slug(),
                teacher.subject(),
                teacher.bio(),
                courseViews,
                path.getCreatedAt()
        );
    }

    private PublicCourseSummaryView toCourseSummaryView(Course course, PublicTeacherProfileView teacher) {
        return new PublicCourseSummaryView(
                course.getId(),
                course.getTitle(),
                course.getSlug(),
                course.getDescription(),
                course.getGradeLevel(),
                course.getCoverKey(),
                course.getPriceMinor(),
                course.getCurrency(),
                formatPrice(course.getPriceMinor(), course.getCurrency()),
                course.getPublishedAt(),
                course.getTeacherId(),
                teacher != null ? teacher.displayName() : "",
                teacher != null ? teacher.slug() : "",
                teacher != null ? teacher.subject() : ""
        );
    }

    private static String formatPrice(int priceMinor, String currency) {
        double mainUnits = priceMinor / 100.0;
        return String.format(Locale.US, "%.2f %s", mainUnits, currency);
    }

    private static Sort resolveSort(String sortBy, String sortDir) {
        Sort.Direction direction = "asc".equalsIgnoreCase(sortDir) ? Sort.Direction.ASC : Sort.Direction.DESC;
        if ("price".equalsIgnoreCase(sortBy) || "priceMinor".equalsIgnoreCase(sortBy)) {
            return Sort.by(direction, "priceMinor");
        }
        if ("title".equalsIgnoreCase(sortBy)) {
            return Sort.by(direction, "title");
        }
        return Sort.by(direction, "createdAt");
    }
}
