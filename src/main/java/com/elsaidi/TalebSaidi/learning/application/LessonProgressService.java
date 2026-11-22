package com.elsaidi.TalebSaidi.learning.application;

import com.elsaidi.TalebSaidi.catalog.application.CourseCatalogGateway;
import com.elsaidi.TalebSaidi.catalog.application.CourseSummaryDto;
import com.elsaidi.TalebSaidi.catalog.application.PublishedLessonSummaryDto;
import com.elsaidi.TalebSaidi.catalog.domain.CourseStatus;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.enrollment.application.EnrollmentAccessPolicy;
import com.elsaidi.TalebSaidi.learning.api.CourseProgressSummaryView;
import com.elsaidi.TalebSaidi.learning.api.LessonProgressView;
import com.elsaidi.TalebSaidi.learning.api.UpdateLessonProgressRequest;
import com.elsaidi.TalebSaidi.learning.domain.LessonProgress;
import com.elsaidi.TalebSaidi.learning.domain.LessonProgressStatus;
import com.elsaidi.TalebSaidi.learning.infrastructure.LessonProgressRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Single-source-of-truth learning progress orchestration service (LRN-001, D-009, BR-01, BR-15).
 *
 * <p><strong>Architectural & Concurrency Guarantees:</strong>
 * <ul>
 *   <li>Strictly decoupled from {@code catalog} and {@code enrollment} internals via {@link CourseCatalogGateway}
 *       and {@link EnrollmentAccessPolicy} (Modular Monolith / ArchUnit compliant).</li>
 *   <li>Enforces BR-01 fail-closed 404 on unpublished/hidden lessons and active enrollment for non-preview lessons.</li>
 *   <li>Uses PostgreSQL {@code INSERT ... ON CONFLICT DO NOTHING} followed by {@code FOR UPDATE} lock so concurrent
 *       progress updates for the same {@code (student_id, lesson_id)} never collide or lose watched seconds.</li>
 * </ul>
 * </p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LessonProgressService {

    private final LessonProgressRepository lessonProgressRepository;
    private final CourseCatalogGateway courseCatalogGateway;
    private final EnrollmentAccessPolicy enrollmentAccessPolicy;

    /**
     * Records or updates a student's lesson resume position and watched time, applying the 60% completion rule (D-009).
     */
    @Transactional
    public LessonProgressView recordProgress(
            UUID studentId,
            UUID courseId,
            UUID lessonId,
            UpdateLessonProgressRequest request) {
        Objects.requireNonNull(studentId, "studentId must not be null");
        Objects.requireNonNull(courseId, "courseId must not be null");
        Objects.requireNonNull(lessonId, "lessonId must not be null");
        Objects.requireNonNull(request, "request must not be null");

        PublishedLessonSummaryDto lesson = requirePublishedLessonWithAccess(studentId, courseId, lessonId);
        Instant now = Instant.now();

        // Concurrency-safe upsert + row lock on composite PK (student_id, lesson_id)
        lessonProgressRepository.ensureRowExists(studentId, lessonId, now);
        LessonProgress progress = lessonProgressRepository.findByStudentIdAndLessonIdForUpdate(studentId, lessonId)
                .orElseThrow(() -> new BusinessException(ErrorCode.INTERNAL_SERVER_ERROR, "Failed to lock lesson progress row"));

        progress.recordActivity(
                request.lastPositionSec(),
                request.watchedDeltaSec(),
                Boolean.TRUE.equals(request.markCompleted()),
                lesson.durationSec(),
                now
        );
        LessonProgress saved = lessonProgressRepository.saveAndFlush(progress);

        return toView(studentId, lesson, saved);
    }

    /**
     * Processes periodic video playback heartbeat (~30s intervals), updating resume position,
     * accumulating honest watched seconds with max 60s per-ping delta cap, and enforcing
     * the lesson max_views ceiling (MED-006, BR-15, D-009).
     */
    @Transactional
    public LessonProgressView processHeartbeat(
            UUID studentId,
            UUID courseId,
            UUID lessonId,
            com.elsaidi.TalebSaidi.learning.api.LessonHeartbeatRequest request) {
        Objects.requireNonNull(studentId, "studentId must not be null");
        Objects.requireNonNull(courseId, "courseId must not be null");
        Objects.requireNonNull(lessonId, "lessonId must not be null");
        Objects.requireNonNull(request, "request must not be null");

        PublishedLessonSummaryDto lesson = requirePublishedLessonWithAccess(studentId, courseId, lessonId);
        Instant now = Instant.now();

        // Concurrency-safe upsert + row lock on composite PK (student_id, lesson_id)
        lessonProgressRepository.ensureRowExists(studentId, lessonId, now);
        LessonProgress progress = lessonProgressRepository.findByStudentIdAndLessonIdForUpdate(studentId, lessonId)
                .orElseThrow(() -> new BusinessException(ErrorCode.INTERNAL_SERVER_ERROR, "Failed to lock lesson progress row"));

        // Enforce max_views rule (BR-15): if a new playback session is signaled
        if (Boolean.TRUE.equals(request.startSession())) {
            if (lesson.maxViews() != null && progress.getViewsUsed() >= lesson.maxViews()) {
                throw new BusinessException(
                        ErrorCode.LESSON_MAX_VIEWS_EXCEEDED,
                        "Maximum allowed views (" + lesson.maxViews() + ") reached for this lesson");
            }
            progress.incrementViewsUsed(now);
        } else if (lesson.maxViews() != null && progress.getViewsUsed() > lesson.maxViews()) {
            throw new BusinessException(
                    ErrorCode.LESSON_MAX_VIEWS_EXCEEDED,
                    "Maximum allowed views reached for this lesson");
        }

        // Record activity: update resume position and accumulate watched seconds
        progress.recordActivity(
                request.positionSec(),
                request.deltaSec(),
                false,
                lesson.durationSec(),
                now
        );
        LessonProgress saved = lessonProgressRepository.saveAndFlush(progress);

        return toView(studentId, lesson, saved);
    }

    /**
     * Retrieves a student's progress and resume position for a single published lesson.
     * Returns canonical {@link LessonProgressStatus#NOT_STARTED} if the student has not yet started the lesson.
     */
    @Transactional(readOnly = true)
    public LessonProgressView getLessonProgress(UUID studentId, UUID courseId, UUID lessonId) {
        Objects.requireNonNull(studentId, "studentId must not be null");
        Objects.requireNonNull(courseId, "courseId must not be null");
        Objects.requireNonNull(lessonId, "lessonId must not be null");

        PublishedLessonSummaryDto lesson = requirePublishedLessonWithAccess(studentId, courseId, lessonId);
        Optional<LessonProgress> progressOpt = lessonProgressRepository.findByIdStudentIdAndIdLessonId(studentId, lessonId);

        return progressOpt
                .map(p -> toView(studentId, lesson, p))
                .orElseGet(() -> notStartedView(studentId, lesson));
    }

    /**
     * Computes unified course-level progress, completion percentage, last activity timestamp,
     * and recommended resume lesson from the single {@code lesson_progress} source of truth (LRN-001 DoD).
     */
    @Transactional(readOnly = true)
    public CourseProgressSummaryView getCourseProgress(UUID studentId, UUID courseId) {
        Objects.requireNonNull(studentId, "studentId must not be null");
        Objects.requireNonNull(courseId, "courseId must not be null");

        CourseSummaryDto course = courseCatalogGateway.findCourseSummary(courseId)
                .filter(c -> c.status() == CourseStatus.PUBLISHED)
                .orElseThrow(() -> new BusinessException(ErrorCode.COURSE_NOT_FOUND, "Course not found"));

        enrollmentAccessPolicy.assertCanAccessCourse(studentId, courseId);

        List<PublishedLessonSummaryDto> publishedLessons = courseCatalogGateway.findPublishedLessonsForCourse(courseId);
        List<UUID> lessonIds = publishedLessons.stream().map(PublishedLessonSummaryDto::lessonId).toList();

        Map<UUID, LessonProgress> progressByLessonId = lessonIds.isEmpty()
                ? Map.of()
                : lessonProgressRepository.findAllByIdStudentIdAndIdLessonIdIn(studentId, lessonIds).stream()
                        .collect(Collectors.toMap(LessonProgress::getLessonId, Function.identity()));

        int completedCount = 0;
        int inProgressCount = 0;
        int notStartedCount = 0;
        Instant latestActivity = null;
        LessonProgressView mostRecentInProgress = null;
        UUID firstNotStartedId = null;

        List<LessonProgressView> lessonViews = new ArrayList<>(publishedLessons.size());
        for (PublishedLessonSummaryDto lesson : publishedLessons) {
            LessonProgress p = progressByLessonId.get(lesson.lessonId());
            LessonProgressView view = (p != null) ? toView(studentId, lesson, p) : notStartedView(studentId, lesson);
            lessonViews.add(view);

            switch (view.status()) {
                case COMPLETED -> completedCount++;
                case IN_PROGRESS -> {
                    inProgressCount++;
                    if (mostRecentInProgress == null
                            || (view.lastActivityAt() != null
                                && (mostRecentInProgress.lastActivityAt() == null
                                    || view.lastActivityAt().isAfter(mostRecentInProgress.lastActivityAt())))) {
                        mostRecentInProgress = view;
                    }
                }
                case NOT_STARTED -> {
                    notStartedCount++;
                    if (firstNotStartedId == null) {
                        firstNotStartedId = view.lessonId();
                    }
                }
            }

            if (view.lastActivityAt() != null && (latestActivity == null || view.lastActivityAt().isAfter(latestActivity))) {
                latestActivity = view.lastActivityAt();
            }
        }

        int totalLessons = publishedLessons.size();
        int coursePercent = totalLessons == 0 ? 0 : (int) Math.min(100L, ((long) completedCount * 100L) / totalLessons);

        // Resume target: most recently active IN_PROGRESS lesson -> else first NOT_STARTED lesson -> else last active lesson
        UUID resumeLessonId = null;
        if (mostRecentInProgress != null) {
            resumeLessonId = mostRecentInProgress.lessonId();
        } else if (firstNotStartedId != null) {
            resumeLessonId = firstNotStartedId;
        } else if (!lessonViews.isEmpty()) {
            resumeLessonId = lessonViews.stream()
                    .filter(v -> v.lastActivityAt() != null)
                    .max(Comparator.comparing(LessonProgressView::lastActivityAt))
                    .map(LessonProgressView::lessonId)
                    .orElse(lessonViews.getFirst().lessonId());
        }

        return new CourseProgressSummaryView(
                studentId,
                course.id(),
                course.title(),
                totalLessons,
                completedCount,
                inProgressCount,
                notStartedCount,
                coursePercent,
                resumeLessonId,
                latestActivity,
                lessonViews
        );
    }

    private PublishedLessonSummaryDto requirePublishedLessonWithAccess(UUID studentId, UUID courseId, UUID lessonId) {
        PublishedLessonSummaryDto lesson = courseCatalogGateway.findPublishedLessonSummary(courseId, lessonId)
                .orElseThrow(() -> new BusinessException(ErrorCode.LESSON_NOT_FOUND, "Lesson not found"));

        if (!lesson.freePreview()) {
            enrollmentAccessPolicy.assertCanAccessCourse(studentId, courseId);
        }
        return lesson;
    }

    private LessonProgressView toView(UUID studentId, PublishedLessonSummaryDto lesson, LessonProgress progress) {
        LessonProgressStatus status = progress.resolveStatus();
        return new LessonProgressView(
                studentId,
                lesson.courseId(),
                lesson.lessonId(),
                lesson.title(),
                status,
                progress.getLastPositionSec(),
                progress.getWatchedSec(),
                lesson.durationSec(),
                progress.calculateCompletionPercent(lesson.durationSec()),
                progress.getViewsUsed(),
                lesson.maxViews(),
                status == LessonProgressStatus.COMPLETED,
                progress.getCompletedAt(),
                progress.getUpdatedAt()
        );
    }

    private LessonProgressView notStartedView(UUID studentId, PublishedLessonSummaryDto lesson) {
        return new LessonProgressView(
                studentId,
                lesson.courseId(),
                lesson.lessonId(),
                lesson.title(),
                LessonProgressStatus.NOT_STARTED,
                0,
                0,
                lesson.durationSec(),
                0,
                0,
                lesson.maxViews(),
                false,
                null,
                null
        );
    }
}
