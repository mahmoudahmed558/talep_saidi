package com.elsaidi.TalebSaidi.catalog.application;

import com.elsaidi.TalebSaidi.catalog.domain.Course;
import com.elsaidi.TalebSaidi.catalog.domain.CourseSection;
import com.elsaidi.TalebSaidi.catalog.domain.Lesson;
import com.elsaidi.TalebSaidi.catalog.infrastructure.CourseRepository;
import com.elsaidi.TalebSaidi.catalog.infrastructure.CourseSectionRepository;
import com.elsaidi.TalebSaidi.catalog.infrastructure.LessonRepository;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.media.application.VideoAssetCatalogGateway;
import com.elsaidi.TalebSaidi.media.application.VideoAssetSummary;
import com.elsaidi.TalebSaidi.teacherspace.application.TeacherSpaceService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Public application-layer gateway inside {@code catalog.application} allowing other modules (e.g. {@code enrollment},
 * {@code learning}) to look up course and published lesson metadata without depending directly on
 * {@code catalog.infrastructure} or JPA entities.
 */
@Service
@RequiredArgsConstructor
public class CourseCatalogGateway {

    private final CourseRepository courseRepository;
    private final CourseSectionRepository courseSectionRepository;
    private final LessonRepository lessonRepository;
    private final VideoAssetCatalogGateway videoAssetCatalogGateway;
    private final TeacherSpaceService teacherSpaceService;

    @Transactional(readOnly = true)
    public Optional<CourseSummaryDto> findCourseSummary(UUID courseId) {
        if (courseId == null) {
            return Optional.empty();
        }
        return courseRepository.findById(courseId).map(this::toDto);
    }

    @Transactional(readOnly = true)
    public Map<UUID, CourseSummaryDto> findCoursesSummary(Collection<UUID> courseIds) {
        if (courseIds == null || courseIds.isEmpty()) {
            return Collections.emptyMap();
        }
        return courseRepository.findAllById(courseIds).stream()
                .map(this::toDto)
                .collect(Collectors.toMap(CourseSummaryDto::id, c -> c));
    }

    @Transactional(readOnly = true)
    public Map<UUID, CourseSummaryDto> findCoursesByTeacherId(UUID teacherId) {
        if (teacherId == null) {
            return Collections.emptyMap();
        }
        return courseRepository.findAllByTeacherId(teacherId).stream()
                .map(this::toDto)
                .collect(Collectors.toMap(CourseSummaryDto::id, c -> c));
    }

    /**
     * Batch-resolves lesson titles by IDs for cross-module authoring projections (e.g., TeacherAssessmentView)
     * without N+1 queries or direct entity coupling.
     */
    @Transactional(readOnly = true)
    public Map<UUID, String> findLessonTitlesByIds(Collection<UUID> lessonIds) {
        if (lessonIds == null || lessonIds.isEmpty()) {
            return Collections.emptyMap();
        }
        return lessonRepository.findAllById(lessonIds).stream()
                .collect(Collectors.toMap(Lesson::getId, Lesson::getTitle, (a, b) -> a));
    }

    /**
     * Looks up a lesson inside a course (regardless of publication status) for authoring modules
     * such as {@code assessment} to verify strict lesson-to-course and course-to-teacher ownership (ASM-003, ASM-004).
     */
    @Transactional(readOnly = true)
    public Optional<LessonOwnershipSummaryDto> findLessonOwnership(UUID courseId, UUID lessonId) {
        if (courseId == null || lessonId == null) {
            return Optional.empty();
        }
        Optional<Course> courseOpt = courseRepository.findById(courseId);
        if (courseOpt.isEmpty()) {
            return Optional.empty();
        }
        Course course = courseOpt.get();
        return lessonRepository.findByIdAndCourseId(lessonId, courseId)
                .filter(lesson -> lesson.getDeletedAt() == null)
                .map(lesson -> new LessonOwnershipSummaryDto(
                        lesson.getId(),
                        course.getId(),
                        course.getTeacherId(),
                        lesson.getTitle(),
                        lesson.isPublished(),
                        lesson.isArchived(),
                        lesson.isFreePreview()
                ));
    }

    /**
     * Checks whether a course is currently published and belongs to an active teacher space (BR-01).
     */
    @Transactional(readOnly = true)
    public boolean isCoursePubliclyPublished(UUID courseId) {
        if (courseId == null) {
            return false;
        }
        return courseRepository.findById(courseId)
                .filter(Course::isPubliclyVisible)
                .map(c -> isTeacherActive(c.getTeacherId()))
                .orElse(false);
    }

    /**
     * Looks up a single published, non-archived lesson inside a visible section of a published course
     * belonging to an active teacher space (BR-01 fail-closed).
     */
    @Transactional(readOnly = true)
    public Optional<PublishedLessonSummaryDto> findPublishedLessonSummary(UUID courseId, UUID lessonId) {
        if (courseId == null || lessonId == null) {
            return Optional.empty();
        }
        Optional<Course> courseOpt = courseRepository.findById(courseId);
        if (courseOpt.isEmpty() || !courseOpt.get().isPubliclyVisible() || !isTeacherActive(courseOpt.get().getTeacherId())) {
            return Optional.empty();
        }
        Optional<Lesson> lessonOpt = lessonRepository.findByIdAndCourseId(lessonId, courseId);
        if (lessonOpt.isEmpty()) {
            return Optional.empty();
        }
        Lesson lesson = lessonOpt.get();
        if (!lesson.isPublished() || lesson.isArchived()) {
            return Optional.empty();
        }
        Optional<CourseSection> sectionOpt = courseSectionRepository.findById(lesson.getSectionId());
        if (sectionOpt.isEmpty() || !sectionOpt.get().getCourseId().equals(courseId) || sectionOpt.get().isHidden()) {
            return Optional.empty();
        }
        return Optional.of(toPublishedLessonDto(lesson));
    }

    /**
     * Lists all published, non-archived lessons inside visible sections of a published course
     * in canonical syllabus order (LRN-001 single source of truth).
     */
    @Transactional(readOnly = true)
    public List<PublishedLessonSummaryDto> findPublishedLessonsForCourse(UUID courseId) {
        if (courseId == null) {
            return List.of();
        }
        Optional<Course> courseOpt = courseRepository.findById(courseId);
        if (courseOpt.isEmpty() || !courseOpt.get().isPublished() || !isTeacherActive(courseOpt.get().getTeacherId())) {
            return List.of();
        }
        List<CourseSection> sections = courseSectionRepository.findAllByCourseIdOrderBySortOrderAscCreatedAtAsc(courseId);
        List<PublishedLessonSummaryDto> result = new ArrayList<>();
        for (CourseSection section : sections) {
            if (section.isHidden()) {
                continue;
            }
            List<Lesson> lessons = lessonRepository
                    .findAllBySectionIdAndDeletedAtIsNullOrderBySortOrderAscCreatedAtAsc(section.getId());
            for (Lesson lesson : lessons) {
                if (lesson.isPublished() && !lesson.isArchived()) {
                    result.add(toPublishedLessonDto(lesson));
                }
            }
        }
        return result;
    }

    private boolean isTeacherActive(UUID teacherId) {
        try {
            teacherSpaceService.getPublicTeacherProfile(teacherId);
            return true;
        } catch (BusinessException ex) {
            return false;
        }
    }

    private PublishedLessonSummaryDto toPublishedLessonDto(Lesson lesson) {
        Integer durationSec = null;
        if (lesson.getVideoAssetId() != null
                && lesson.getDeliveryType() != com.elsaidi.TalebSaidi.catalog.domain.LessonDeliveryType.READING) {
            durationSec = videoAssetCatalogGateway.findAssetSummary(lesson.getVideoAssetId())
                    .map(VideoAssetSummary::durationSec)
                    .orElse(null);
        }
        return new PublishedLessonSummaryDto(
                lesson.getId(),
                lesson.getCourseId(),
                lesson.getSectionId(),
                lesson.getTitle(),
                lesson.getSortOrder(),
                lesson.isFreePreview(),
                lesson.getMaxViews(),
                durationSec
        );
    }

    private CourseSummaryDto toDto(Course c) {
        return new CourseSummaryDto(
                c.getId(),
                c.getTeacherId(),
                c.getTitle(),
                c.getSlug(),
                c.getStatus(),
                c.getCoverKey(),
                c.getGradeLevel(),
                c.getPriceMinor(),
                c.getCurrency()
        );
    }
}
