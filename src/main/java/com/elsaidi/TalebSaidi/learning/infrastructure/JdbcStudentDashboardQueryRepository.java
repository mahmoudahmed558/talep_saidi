package com.elsaidi.TalebSaidi.learning.infrastructure;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.learning.api.StudentDashboardView;
import com.elsaidi.TalebSaidi.learning.api.StudentDashboardView.DashboardAssessmentCard;
import com.elsaidi.TalebSaidi.learning.api.StudentDashboardView.DashboardStats;
import com.elsaidi.TalebSaidi.learning.api.StudentDashboardView.EnrolledCourseCard;
import com.elsaidi.TalebSaidi.learning.api.StudentDashboardView.RecentAttemptResultCard;
import com.elsaidi.TalebSaidi.learning.api.StudentDashboardView.RecentNotificationCard;
import com.elsaidi.TalebSaidi.learning.api.StudentDashboardView.ResumeLessonCard;
import com.elsaidi.TalebSaidi.learning.api.StudentDashboardView.StudentProfileSummary;
import com.elsaidi.TalebSaidi.learning.application.StudentDashboardQueryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Bounded JDBC query adapter for LRN-003 («ساحة الدار»).
 * Executes a fixed small number of indexed SQL queries strictly scoped by {@code :studentId},
 * enforces {@code ASM-014} result disclosure policy so unreleased scores are never leaked,
 * and filters out hidden sections or unpublished/deleted lessons (BR-01).
 */
@Repository
@RequiredArgsConstructor
public class JdbcStudentDashboardQueryRepository implements StudentDashboardQueryRepository {

    private final NamedParameterJdbcTemplate namedJdbc;

    @Override
    public StudentDashboardView fetchDashboard(
            UUID studentId,
            Instant now,
            int coursesLimit,
            int assessmentsLimit,
            int notificationsLimit) {

        OffsetDateTime nowOdt = OffsetDateTime.ofInstant(now, ZoneOffset.UTC);

        // 1. Student profile summary
        StudentProfileSummary profile = queryProfile(studentId);

        // 2. All active enrolled published courses for accurate totals & bounded course cards
        List<RawEnrollmentRow> activeEnrollments = queryActiveEnrollments(studentId, nowOdt);

        Map<UUID, List<RawLessonRow>> lessonsByCourseId = activeEnrollments.isEmpty()
                ? Map.of()
                : queryVisibleLessonsWithProgress(
                        studentId,
                        activeEnrollments.stream().map(RawEnrollmentRow::courseId).toList()
                );

        long totalWatchedSec = queryTotalWatchedSeconds(studentId);

        int completedCoursesCount = 0;
        int totalPublishedLessonsCount = 0;
        int completedLessonsCount = 0;
        ResumeLessonCard bestInProgressResume = null;
        ResumeLessonCard fallbackNotStartedResume = null;

        List<EnrolledCourseCard> allCourseCards = new ArrayList<>(activeEnrollments.size());

        for (RawEnrollmentRow enrollment : activeEnrollments) {
            List<RawLessonRow> lessons = lessonsByCourseId.getOrDefault(enrollment.courseId(), List.of());
            int courseTotal = lessons.size();
            int courseCompleted = 0;
            int courseInProgress = 0;
            Instant latestCourseActivity = null;
            RawLessonRow mostRecentInProgress = null;
            RawLessonRow firstNotStarted = null;

            for (RawLessonRow lesson : lessons) {
                boolean isCompleted = lesson.completedAt() != null;
                boolean isInProgress = !isCompleted && (lesson.watchedSec() > 0 || lesson.lastPositionSec() > 0);

                if (isCompleted) {
                    courseCompleted++;
                } else if (isInProgress) {
                    courseInProgress++;
                    if (mostRecentInProgress == null
                            || (lesson.progressUpdatedAt() != null
                                && (mostRecentInProgress.progressUpdatedAt() == null
                                    || lesson.progressUpdatedAt().isAfter(mostRecentInProgress.progressUpdatedAt())))) {
                        mostRecentInProgress = lesson;
                    }
                } else if (firstNotStarted == null) {
                    firstNotStarted = lesson;
                }

                if (lesson.progressUpdatedAt() != null
                        && (latestCourseActivity == null || lesson.progressUpdatedAt().isAfter(latestCourseActivity))) {
                    latestCourseActivity = lesson.progressUpdatedAt();
                }
            }

            totalPublishedLessonsCount += courseTotal;
            completedLessonsCount += courseCompleted;
            int coursePercent = courseTotal == 0
                    ? 0
                    : (int) Math.min(100L, ((long) courseCompleted * 100L) / courseTotal);
            if (courseTotal > 0 && courseCompleted == courseTotal) {
                completedCoursesCount++;
            }

            RawLessonRow targetLesson = mostRecentInProgress != null
                    ? mostRecentInProgress
                    : (firstNotStarted != null ? firstNotStarted : (lessons.isEmpty() ? null : lessons.getFirst()));

            if (mostRecentInProgress != null) {
                ResumeLessonCard candidate = toResumeCard(enrollment, mostRecentInProgress);
                if (bestInProgressResume == null
                        || (candidate.lastActivityAt() != null
                            && (bestInProgressResume.lastActivityAt() == null
                                || candidate.lastActivityAt().isAfter(bestInProgressResume.lastActivityAt())))) {
                    bestInProgressResume = candidate;
                }
            } else if (fallbackNotStartedResume == null && firstNotStarted != null) {
                fallbackNotStartedResume = toResumeCard(enrollment, firstNotStarted);
            }

            allCourseCards.add(new EnrolledCourseCard(
                    enrollment.enrollmentId(),
                    enrollment.courseId(),
                    enrollment.title(),
                    enrollment.slug(),
                    enrollment.gradeLevel(),
                    enrollment.coverKey(),
                    enrollment.teacherId(),
                    enrollment.teacherDisplayName(),
                    enrollment.teacherSlug(),
                    enrollment.subject(),
                    enrollment.enrolledAt(),
                    enrollment.expiresAt(),
                    courseTotal,
                    courseCompleted,
                    courseInProgress,
                    coursePercent,
                    targetLesson != null ? targetLesson.lessonId() : null,
                    targetLesson != null ? targetLesson.lessonTitle() : null,
                    targetLesson != null ? targetLesson.lastPositionSec() : 0,
                    latestCourseActivity
            ));
        }

        // Order courses: most recently active first, then most recently enrolled
        allCourseCards.sort(Comparator
                .comparing(EnrolledCourseCard::lastActivityAt, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(EnrolledCourseCard::enrolledAt, Comparator.nullsLast(Comparator.reverseOrder())));

        List<EnrolledCourseCard> boundedCourses = allCourseCards.size() > coursesLimit
                ? List.copyOf(allCourseCards.subList(0, coursesLimit))
                : List.copyOf(allCourseCards);

        ResumeLessonCard globalResume = bestInProgressResume != null ? bestInProgressResume : fallbackNotStartedResume;

        // 3. Assessments across active enrolled courses (available vs upcoming)
        List<RawAssessmentRow> rawAssessments = activeEnrollments.isEmpty()
                ? List.of()
                : queryPublishedAssessmentsForStudent(studentId, nowOdt);

        List<DashboardAssessmentCard> availableAll = new ArrayList<>();
        List<DashboardAssessmentCard> upcomingAll = new ArrayList<>();

        for (RawAssessmentRow row : rawAssessments) {
            DashboardAssessmentCard card = new DashboardAssessmentCard(
                    row.examId(),
                    row.courseId(),
                    row.courseTitle(),
                    row.lessonId(),
                    row.lessonTitle(),
                    row.kind(),
                    row.title(),
                    row.startsAt(),
                    row.endsAt(),
                    row.durationMin(),
                    row.totalMarks(),
                    row.maxAttempts(),
                    row.attemptsUsed(),
                    row.scoreAggregationPolicy(),
                    row.answerRevealPolicy(),
                    row.activeAttemptId(),
                    row.activeAttemptDeadlineAt()
            );

            if (row.startsAt() != null && row.startsAt().isAfter(now)) {
                upcomingAll.add(card);
            } else {
                boolean windowOpen = row.endsAt() == null || row.endsAt().isAfter(now);
                boolean canTakeOrResume = row.activeAttemptId() != null || row.attemptsUsed() < row.maxAttempts();
                if (windowOpen && canTakeOrResume) {
                    availableAll.add(card);
                }
            }
        }

        List<DashboardAssessmentCard> boundedAvailable = availableAll.size() > assessmentsLimit
                ? List.copyOf(availableAll.subList(0, assessmentsLimit))
                : List.copyOf(availableAll);
        List<DashboardAssessmentCard> boundedUpcoming = upcomingAll.size() > assessmentsLimit
                ? List.copyOf(upcomingAll.subList(0, assessmentsLimit))
                : List.copyOf(upcomingAll);

        // 4. Recent submitted attempts with strict ASM-014 result disclosure enforcement
        List<RecentAttemptResultCard> recentAttempts = queryRecentAttempts(studentId, now, assessmentsLimit);

        // 5. Notifications summary
        long unreadNotificationsCount = queryUnreadNotificationsCount(studentId);
        List<RecentNotificationCard> recentNotifications = queryRecentNotifications(studentId, notificationsLimit);

        int overallProgressPercent = totalPublishedLessonsCount == 0
                ? 0
                : (int) Math.min(100L, ((long) completedLessonsCount * 100L) / totalPublishedLessonsCount);

        DashboardStats stats = new DashboardStats(
                activeEnrollments.size(),
                completedCoursesCount,
                totalPublishedLessonsCount,
                completedLessonsCount,
                totalWatchedSec,
                overallProgressPercent,
                availableAll.size(),
                upcomingAll.size(),
                unreadNotificationsCount
        );

        return new StudentDashboardView(
                profile,
                stats,
                globalResume,
                boundedCourses,
                boundedAvailable,
                boundedUpcoming,
                recentAttempts,
                recentNotifications
        );
    }

    private StudentProfileSummary queryProfile(UUID studentId) {
        String sql = """
                SELECT
                    u.id AS student_id,
                    u.full_name AS full_name,
                    u.phone AS phone,
                    sp.grade_level AS grade_level,
                    sp.governorate AS governorate
                FROM users u
                LEFT JOIN student_profiles sp ON sp.user_id = u.id
                WHERE u.id = :studentId
                """;
        List<StudentProfileSummary> rows = namedJdbc.query(
                sql,
                new MapSqlParameterSource("studentId", studentId),
                (rs, rowNum) -> new StudentProfileSummary(
                        rs.getObject("student_id", UUID.class),
                        rs.getString("full_name"),
                        maskPhone(rs.getString("phone")),
                        rs.getString("grade_level"),
                        rs.getString("governorate")
                )
        );
        return rows.stream()
                .findFirst()
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND, "Student account not found"));
    }

    private List<RawEnrollmentRow> queryActiveEnrollments(UUID studentId, OffsetDateTime nowOdt) {
        String sql = """
                SELECT
                    e.id AS enrollment_id,
                    e.course_id AS course_id,
                    c.title AS title,
                    c.slug AS slug,
                    c.grade_level AS grade_level,
                    c.cover_key AS cover_key,
                    c.teacher_id AS teacher_id,
                    tp.display_name AS teacher_display_name,
                    tp.slug AS teacher_slug,
                    tp.subject AS subject,
                    e.created_at AS enrolled_at,
                    e.expires_at AS expires_at
                FROM enrollments e
                JOIN courses c ON c.id = e.course_id
                JOIN teacher_profiles tp ON tp.user_id = c.teacher_id
                WHERE e.student_id = :studentId
                  AND e.status = 'ACTIVE'
                  AND e.starts_at <= :now
                  AND (e.expires_at IS NULL OR e.expires_at > :now)
                  AND c.status = 'PUBLISHED'
                  AND tp.status = 'ACTIVE'
                ORDER BY e.created_at DESC
                """;
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("studentId", studentId)
                .addValue("now", nowOdt);
        return namedJdbc.query(sql, params, (rs, rowNum) -> new RawEnrollmentRow(
                rs.getObject("enrollment_id", UUID.class),
                rs.getObject("course_id", UUID.class),
                rs.getString("title"),
                rs.getString("slug"),
                rs.getString("grade_level"),
                rs.getString("cover_key"),
                rs.getObject("teacher_id", UUID.class),
                rs.getString("teacher_display_name"),
                rs.getString("teacher_slug"),
                rs.getString("subject"),
                toInstant(rs.getTimestamp("enrolled_at")),
                toInstant(rs.getTimestamp("expires_at"))
        ));
    }

    private Map<UUID, List<RawLessonRow>> queryVisibleLessonsWithProgress(UUID studentId, List<UUID> courseIds) {
        String sql = """
                SELECT
                    l.course_id AS course_id,
                    l.id AS lesson_id,
                    l.title AS lesson_title,
                    va.duration_sec AS duration_sec,
                    COALESCE(lp.last_position_sec, 0) AS last_position_sec,
                    COALESCE(lp.watched_sec, 0) AS watched_sec,
                    lp.completed_at AS completed_at,
                    lp.updated_at AS progress_updated_at
                FROM lessons l
                JOIN course_sections cs ON cs.id = l.section_id AND cs.course_id = l.course_id
                LEFT JOIN video_assets va ON va.id = l.video_asset_id
                LEFT JOIN lesson_progress lp ON lp.lesson_id = l.id AND lp.student_id = :studentId
                WHERE l.course_id IN (:courseIds)
                  AND cs.hidden = FALSE
                  AND l.status = 'PUBLISHED'
                  AND l.deleted_at IS NULL
                ORDER BY l.course_id, cs.sort_order ASC, l.sort_order ASC
                """;
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("studentId", studentId)
                .addValue("courseIds", courseIds);

        Map<UUID, List<RawLessonRow>> grouped = new LinkedHashMap<>();
        namedJdbc.query(sql, params, rs -> {
            UUID courseId = rs.getObject("course_id", UUID.class);
            Integer durationSec = (Integer) rs.getObject("duration_sec");
            RawLessonRow row = new RawLessonRow(
                    courseId,
                    rs.getObject("lesson_id", UUID.class),
                    rs.getString("lesson_title"),
                    durationSec,
                    rs.getInt("last_position_sec"),
                    rs.getInt("watched_sec"),
                    toInstant(rs.getTimestamp("completed_at")),
                    toInstant(rs.getTimestamp("progress_updated_at"))
            );
            grouped.computeIfAbsent(courseId, k -> new ArrayList<>()).add(row);
        });
        return grouped;
    }

    private long queryTotalWatchedSeconds(UUID studentId) {
        String sql = "SELECT COALESCE(SUM(watched_sec), 0) FROM lesson_progress WHERE student_id = :studentId";
        Long val = namedJdbc.queryForObject(sql, new MapSqlParameterSource("studentId", studentId), Long.class);
        return val != null ? val : 0L;
    }

    private List<RawAssessmentRow> queryPublishedAssessmentsForStudent(UUID studentId, OffsetDateTime nowOdt) {
        String sql = """
                SELECT
                    ex.id AS exam_id,
                    ex.course_id AS course_id,
                    c.title AS course_title,
                    ex.lesson_id AS lesson_id,
                    l_ref.title AS lesson_title,
                    ex.kind AS kind,
                    ex.title AS title,
                    ex.starts_at AS starts_at,
                    ex.ends_at AS ends_at,
                    ex.duration_min AS duration_min,
                    ex.total_marks AS total_marks,
                    ex.max_attempts AS max_attempts,
                    ex.score_aggregation_policy AS score_aggregation_policy,
                    ex.answer_reveal_policy AS answer_reveal_policy,
                    COALESCE(att.attempts_used, 0) AS attempts_used,
                    active_att.id AS active_attempt_id,
                    active_att.deadline_at AS active_attempt_deadline_at
                FROM enrollments e
                JOIN courses c ON c.id = e.course_id
                JOIN teacher_profiles tp ON tp.user_id = c.teacher_id
                JOIN exams ex ON ex.course_id = c.id
                LEFT JOIN lessons l_ref ON l_ref.id = ex.lesson_id
                LEFT JOIN LATERAL (
                    SELECT COUNT(*)::int AS attempts_used
                    FROM exam_attempts ea
                    WHERE ea.exam_id = ex.id
                      AND ea.student_id = :studentId
                      AND ea.status IN ('PENDING_MANUAL', 'GRADED')
                ) att ON TRUE
                LEFT JOIN LATERAL (
                    SELECT ea.id, ea.deadline_at
                    FROM exam_attempts ea
                    WHERE ea.exam_id = ex.id
                      AND ea.student_id = :studentId
                      AND ea.status = 'IN_PROGRESS'
                    LIMIT 1
                ) active_att ON TRUE
                WHERE e.student_id = :studentId
                  AND e.status = 'ACTIVE'
                  AND e.starts_at <= :now
                  AND (e.expires_at IS NULL OR e.expires_at > :now)
                  AND c.status = 'PUBLISHED'
                  AND tp.status = 'ACTIVE'
                  AND ex.status = 'PUBLISHED'
                  AND (
                      ex.lesson_id IS NULL
                      OR EXISTS (
                          SELECT 1
                          FROM lessons l
                          JOIN course_sections cs ON cs.id = l.section_id AND cs.course_id = l.course_id
                          WHERE l.id = ex.lesson_id
                            AND l.status = 'PUBLISHED'
                            AND l.deleted_at IS NULL
                            AND cs.hidden = FALSE
                      )
                  )
                ORDER BY COALESCE(ex.starts_at, ex.created_at) ASC
                """;
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("studentId", studentId)
                .addValue("now", nowOdt);

        return namedJdbc.query(sql, params, (rs, rowNum) -> new RawAssessmentRow(
                rs.getObject("exam_id", UUID.class),
                rs.getObject("course_id", UUID.class),
                rs.getString("course_title"),
                rs.getObject("lesson_id", UUID.class),
                rs.getString("lesson_title"),
                rs.getString("kind"),
                rs.getString("title"),
                toInstant(rs.getTimestamp("starts_at")),
                toInstant(rs.getTimestamp("ends_at")),
                (Integer) rs.getObject("duration_min"),
                rs.getBigDecimal("total_marks"),
                rs.getInt("max_attempts"),
                rs.getInt("attempts_used"),
                rs.getString("score_aggregation_policy"),
                rs.getString("answer_reveal_policy"),
                rs.getObject("active_attempt_id", UUID.class),
                toInstant(rs.getTimestamp("active_attempt_deadline_at"))
        ));
    }

    private List<RecentAttemptResultCard> queryRecentAttempts(UUID studentId, Instant now, int limit) {
        String sql = """
                SELECT
                    ea.id AS attempt_id,
                    ea.exam_id AS exam_id,
                    ex.title AS exam_title,
                    ex.kind AS kind,
                    ex.course_id AS course_id,
                    c.title AS course_title,
                    ea.attempt_no AS attempt_no,
                    ex.max_attempts AS max_attempts,
                    ea.status AS status,
                    ex.result_policy AS result_policy,
                    ex.answer_reveal_policy AS answer_reveal_policy,
                    ex.score_aggregation_policy AS score_aggregation_policy,
                    ex.ends_at AS ends_at,
                    ex.results_released_at AS results_released_at,
                    ea.submitted_at AS submitted_at,
                    ex.total_marks AS total_marks,
                    ea.final_score AS final_score
                FROM exam_attempts ea
                JOIN exams ex ON ex.id = ea.exam_id
                JOIN courses c ON c.id = ex.course_id
                WHERE ea.student_id = :studentId
                  AND ea.status IN ('PENDING_MANUAL', 'GRADED')
                ORDER BY ea.submitted_at DESC NULLS LAST
                LIMIT :limit
                """;
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("studentId", studentId)
                .addValue("limit", limit);

        return namedJdbc.query(sql, params, (rs, rowNum) -> {
            String status = rs.getString("status");
            String resultPolicy = rs.getString("result_policy");
            Instant endsAt = toInstant(rs.getTimestamp("ends_at"));
            Instant resultsReleasedAt = toInstant(rs.getTimestamp("results_released_at"));

            // Strict ASM-014 result disclosure policy (aligned with ExamResultPolicy)
            boolean released = resultsReleasedAt != null && !resultsReleasedAt.isAfter(now);
            boolean scoreReleased = "GRADED".equals(status) && switch (resultPolicy) {
                case "IMMEDIATE" -> true;
                case "AFTER_CLOSE" -> released || (endsAt != null && !endsAt.isAfter(now));
                case "MANUAL" -> released;
                default -> false;
            };

            BigDecimal visibleScore = scoreReleased ? rs.getBigDecimal("final_score") : null;

            return new RecentAttemptResultCard(
                    rs.getObject("attempt_id", UUID.class),
                    rs.getObject("exam_id", UUID.class),
                    rs.getString("exam_title"),
                    rs.getString("kind"),
                    rs.getObject("course_id", UUID.class),
                    rs.getString("course_title"),
                    rs.getInt("attempt_no"),
                    rs.getInt("max_attempts"),
                    status,
                    resultPolicy,
                    rs.getString("answer_reveal_policy"),
                    rs.getString("score_aggregation_policy"),
                    toInstant(rs.getTimestamp("submitted_at")),
                    rs.getBigDecimal("total_marks"),
                    scoreReleased,
                    visibleScore
            );
        });
    }

    private long queryUnreadNotificationsCount(UUID studentId) {
        String sql = "SELECT COUNT(*) FROM notifications WHERE user_id = :studentId AND read_at IS NULL";
        Long val = namedJdbc.queryForObject(sql, new MapSqlParameterSource("studentId", studentId), Long.class);
        return val != null ? val : 0L;
    }

    private List<RecentNotificationCard> queryRecentNotifications(UUID studentId, int limit) {
        String sql = """
                SELECT id, type, title, body, read_at, created_at
                FROM notifications
                WHERE user_id = :studentId
                ORDER BY created_at DESC
                LIMIT :limit
                """;
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("studentId", studentId)
                .addValue("limit", limit);
        return namedJdbc.query(sql, params, (rs, rowNum) -> new RecentNotificationCard(
                rs.getLong("id"),
                rs.getString("type"),
                rs.getString("title"),
                rs.getString("body"),
                rs.getTimestamp("read_at") != null,
                toInstant(rs.getTimestamp("created_at"))
        ));
    }

    private static ResumeLessonCard toResumeCard(RawEnrollmentRow enrollment, RawLessonRow lesson) {
        int lessonPercent;
        if (lesson.completedAt() != null) {
            lessonPercent = 100;
        } else if (lesson.durationSec() != null && lesson.durationSec() > 0) {
            lessonPercent = (int) Math.min(99L, ((long) lesson.watchedSec() * 100L) / lesson.durationSec());
        } else {
            lessonPercent = 0;
        }
        return new ResumeLessonCard(
                enrollment.courseId(),
                enrollment.title(),
                enrollment.slug(),
                enrollment.teacherDisplayName(),
                lesson.lessonId(),
                lesson.lessonTitle(),
                lesson.lastPositionSec(),
                lesson.durationSec(),
                lessonPercent,
                lesson.progressUpdatedAt()
        );
    }

    private static Instant toInstant(Timestamp ts) {
        return ts != null ? ts.toInstant() : null;
    }

    private static String maskPhone(String raw) {
        if (raw == null || raw.length() < 7) {
            return "***";
        }
        return raw.substring(0, Math.min(5, raw.length())) + "****" + raw.substring(raw.length() - 2);
    }

    private record RawEnrollmentRow(
            UUID enrollmentId,
            UUID courseId,
            String title,
            String slug,
            String gradeLevel,
            String coverKey,
            UUID teacherId,
            String teacherDisplayName,
            String teacherSlug,
            String subject,
            Instant enrolledAt,
            Instant expiresAt
    ) {
    }

    private record RawLessonRow(
            UUID courseId,
            UUID lessonId,
            String lessonTitle,
            Integer durationSec,
            int lastPositionSec,
            int watchedSec,
            Instant completedAt,
            Instant progressUpdatedAt
    ) {
    }

    private record RawAssessmentRow(
            UUID examId,
            UUID courseId,
            String courseTitle,
            UUID lessonId,
            String lessonTitle,
            String kind,
            String title,
            Instant startsAt,
            Instant endsAt,
            Integer durationMin,
            BigDecimal totalMarks,
            int maxAttempts,
            int attemptsUsed,
            String scoreAggregationPolicy,
            String answerRevealPolicy,
            UUID activeAttemptId,
            Instant activeAttemptDeadlineAt
    ) {
    }
}
