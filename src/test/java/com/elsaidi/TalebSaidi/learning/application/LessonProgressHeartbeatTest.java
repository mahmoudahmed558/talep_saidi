package com.elsaidi.TalebSaidi.learning.application;

import com.elsaidi.TalebSaidi.catalog.application.CourseCatalogGateway;
import com.elsaidi.TalebSaidi.catalog.application.PublishedLessonSummaryDto;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.enrollment.application.EnrollmentAccessPolicy;
import com.elsaidi.TalebSaidi.learning.api.LessonHeartbeatRequest;
import com.elsaidi.TalebSaidi.learning.api.LessonProgressView;
import com.elsaidi.TalebSaidi.learning.domain.LessonProgress;
import com.elsaidi.TalebSaidi.learning.domain.LessonProgressStatus;
import com.elsaidi.TalebSaidi.learning.infrastructure.LessonProgressRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("MED-006: Video Playback Heartbeat & Resume Logic Tests")
class LessonProgressHeartbeatTest {

    @Mock
    private LessonProgressRepository lessonProgressRepository;

    @Mock
    private CourseCatalogGateway courseCatalogGateway;

    @Mock
    private EnrollmentAccessPolicy enrollmentAccessPolicy;

    @InjectMocks
    private LessonProgressService lessonProgressService;

    private UUID studentId;
    private UUID courseId;
    private UUID sectionId;
    private UUID lessonId;
    private PublishedLessonSummaryDto lessonSummary;

    @BeforeEach
    void setUp() {
        studentId = UUID.randomUUID();
        courseId = UUID.randomUUID();
        sectionId = UUID.randomUUID();
        lessonId = UUID.randomUUID();

        lessonSummary = new PublishedLessonSummaryDto(
                lessonId,
                courseId,
                sectionId,
                "شرح التكامل بالتعويض",
                1,
                false,
                3, // maxViews = 3
                1000 // durationSec = 1000s
        );
    }

    @Test
    @DisplayName("Periodic heartbeat records resume position and accumulates honest watched seconds")
    void periodicHeartbeatRecordsPositionAndWatchedSeconds() {
        when(courseCatalogGateway.findPublishedLessonSummary(courseId, lessonId))
                .thenReturn(Optional.of(lessonSummary));

        LessonProgress progress = LessonProgress.initialize(studentId, lessonId, Instant.now());
        when(lessonProgressRepository.findByStudentIdAndLessonIdForUpdate(studentId, lessonId))
                .thenReturn(Optional.of(progress));
        when(lessonProgressRepository.saveAndFlush(any(LessonProgress.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        LessonHeartbeatRequest request = new LessonHeartbeatRequest(30, 30, false, Instant.now());
        LessonProgressView result = lessonProgressService.processHeartbeat(studentId, courseId, lessonId, request);

        assertThat(result.lastPositionSec()).isEqualTo(30);
        assertThat(result.watchedSec()).isEqualTo(30);
        assertThat(result.status()).isEqualTo(LessonProgressStatus.IN_PROGRESS);
        assertThat(result.completed()).isFalse();
        assertThat(result.viewsUsed()).isEqualTo(0);
        assertThat(result.maxViews()).isEqualTo(3);
    }

    @Test
    @DisplayName("Heartbeat with startSession=true increments viewsUsed when under maxViews ceiling (BR-15)")
    void heartbeatWithStartSessionIncrementsViewsUsed() {
        when(courseCatalogGateway.findPublishedLessonSummary(courseId, lessonId))
                .thenReturn(Optional.of(lessonSummary));

        LessonProgress progress = LessonProgress.initialize(studentId, lessonId, Instant.now());
        when(lessonProgressRepository.findByStudentIdAndLessonIdForUpdate(studentId, lessonId))
                .thenReturn(Optional.of(progress));
        when(lessonProgressRepository.saveAndFlush(any(LessonProgress.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        LessonHeartbeatRequest request = new LessonHeartbeatRequest(0, 0, true, Instant.now());
        LessonProgressView result = lessonProgressService.processHeartbeat(studentId, courseId, lessonId, request);

        assertThat(result.viewsUsed()).isEqualTo(1);
        assertThat(result.maxViews()).isEqualTo(3);
        verify(enrollmentAccessPolicy).assertCanAccessCourse(studentId, courseId);
    }

    @Test
    @DisplayName("Heartbeat with startSession=true throws LESSON_MAX_VIEWS_EXCEEDED when maxViews ceiling reached (BR-15)")
    void heartbeatWithStartSessionRejectsWhenMaxViewsReached() {
        when(courseCatalogGateway.findPublishedLessonSummary(courseId, lessonId))
                .thenReturn(Optional.of(lessonSummary));

        LessonProgress progress = LessonProgress.initialize(studentId, lessonId, Instant.now());
        progress.incrementViewsUsed(Instant.now());
        progress.incrementViewsUsed(Instant.now());
        progress.incrementViewsUsed(Instant.now()); // viewsUsed = 3 (equals maxViews)

        when(lessonProgressRepository.findByStudentIdAndLessonIdForUpdate(studentId, lessonId))
                .thenReturn(Optional.of(progress));

        LessonHeartbeatRequest request = new LessonHeartbeatRequest(0, 0, true, Instant.now());

        assertThatThrownBy(() -> lessonProgressService.processHeartbeat(studentId, courseId, lessonId, request))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.LESSON_MAX_VIEWS_EXCEEDED);
    }

    @Test
    @DisplayName("Accumulating >= 60% of video duration completes the lesson (D-009, BR-15)")
    void accumulatingSixtyPercentCompletesLesson() {
        when(courseCatalogGateway.findPublishedLessonSummary(courseId, lessonId))
                .thenReturn(Optional.of(lessonSummary));

        LessonProgress progress = LessonProgress.initialize(studentId, lessonId, Instant.now());
        // pre-watch 580 seconds
        progress.recordActivity(580, 580, false, 1000, Instant.now());

        when(lessonProgressRepository.findByStudentIdAndLessonIdForUpdate(studentId, lessonId))
                .thenReturn(Optional.of(progress));
        when(lessonProgressRepository.saveAndFlush(any(LessonProgress.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        // Heartbeat with +30s watched -> total 610s (61% >= 60%)
        LessonHeartbeatRequest request = new LessonHeartbeatRequest(610, 30, false, Instant.now());
        LessonProgressView result = lessonProgressService.processHeartbeat(studentId, courseId, lessonId, request);

        assertThat(result.status()).isEqualTo(LessonProgressStatus.COMPLETED);
        assertThat(result.completed()).isTrue();
        assertThat(result.completedAt()).isNotNull();
        assertThat(result.completionPercent()).isGreaterThanOrEqualTo(60);
    }

    @Test
    @DisplayName("Rewinding player position updates resume position without losing completed status")
    void rewindingPlayerPositionPreservesCompletedStatus() {
        when(courseCatalogGateway.findPublishedLessonSummary(courseId, lessonId))
                .thenReturn(Optional.of(lessonSummary));

        LessonProgress progress = LessonProgress.initialize(studentId, lessonId, Instant.now());
        progress.recordActivity(400, 400, false, 1000, Instant.now());
        progress.recordActivity(700, 300, false, 1000, Instant.now()); // Already completed (70% >= 60%)

        when(lessonProgressRepository.findByStudentIdAndLessonIdForUpdate(studentId, lessonId))
                .thenReturn(Optional.of(progress));
        when(lessonProgressRepository.saveAndFlush(any(LessonProgress.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        // Student rewinds back to position 50s
        LessonHeartbeatRequest request = new LessonHeartbeatRequest(50, 0, false, Instant.now());
        LessonProgressView result = lessonProgressService.processHeartbeat(studentId, courseId, lessonId, request);

        assertThat(result.lastPositionSec()).isEqualTo(50); // resume position updated
        assertThat(result.watchedSec()).isEqualTo(700); // watched seconds preserved
        assertThat(result.status()).isEqualTo(LessonProgressStatus.COMPLETED); // never regresses
        assertThat(result.completed()).isTrue();
    }
}
