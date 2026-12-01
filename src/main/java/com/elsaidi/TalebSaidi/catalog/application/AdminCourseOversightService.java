package com.elsaidi.TalebSaidi.catalog.application;

import com.elsaidi.TalebSaidi.catalog.api.AdminCourseOversightView;
import com.elsaidi.TalebSaidi.catalog.api.CourseAdminGovernanceEvent;
import com.elsaidi.TalebSaidi.catalog.domain.Course;
import com.elsaidi.TalebSaidi.catalog.domain.CourseGradeLevel;
import com.elsaidi.TalebSaidi.catalog.domain.CourseStatus;
import com.elsaidi.TalebSaidi.catalog.infrastructure.CourseRepository;
import com.elsaidi.TalebSaidi.common.api.PageResponse;
import com.elsaidi.TalebSaidi.common.audit.AuditTrailPublisher;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.security.CorrelationIdHolder;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Super Admin global course & content oversight service supporting emergency suspension/unpublish
 * cleanly distinct from archiving, with owner notifications and before/after audit trails (Wave 07 — ISS-01).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminCourseOversightService {

    private final CourseRepository courseRepository;
    private final JdbcClient jdbcClient;
    private final AuditTrailPublisher auditTrailPublisher;
    private final ApplicationEventPublisher eventPublisher;

    @Transactional(readOnly = true)
    public PageResponse<AdminCourseOversightView> listGlobalCourses(
            CourseStatus status,
            Boolean adminSuspended,
            UUID teacherId,
            CourseGradeLevel gradeLevel,
            String query,
            int page,
            int size) {
        int boundedPage = Math.max(0, page);
        int boundedSize = Math.max(1, Math.min(size, 100));
        int offset = boundedPage * boundedSize;

        StringBuilder where = new StringBuilder(" WHERE 1=1 ");
        Map<String, Object> params = new LinkedHashMap<>();

        if (status != null) {
            where.append(" AND c.status = :status ");
            params.put("status", status.name());
        }
        if (Boolean.TRUE.equals(adminSuspended)) {
            where.append(" AND c.admin_suspended_at IS NOT NULL ");
        } else if (Boolean.FALSE.equals(adminSuspended)) {
            where.append(" AND c.admin_suspended_at IS NULL ");
        }
        if (teacherId != null) {
            where.append(" AND c.teacher_id = :teacherId ");
            params.put("teacherId", teacherId);
        }
        if (gradeLevel != null) {
            where.append(" AND c.grade_level = :gradeLevel ");
            params.put("gradeLevel", gradeLevel.name());
        }
        if (query != null && !query.isBlank()) {
            where.append(" AND (LOWER(c.title) LIKE :q OR LOWER(c.slug) LIKE :q OR LOWER(COALESCE(tp.display_name, '')) LIKE :q) ");
            params.put("q", "%" + query.trim().toLowerCase(Locale.ROOT) + "%");
        }

        String countSql = """
                SELECT COUNT(*)
                FROM courses c
                LEFT JOIN teacher_profiles tp ON tp.user_id = c.teacher_id
                """ + where;
        var countSpec = jdbcClient.sql(countSql);
        for (var e : params.entrySet()) {
            countSpec = countSpec.param(e.getKey(), e.getValue());
        }
        long total = countSpec.query(Long.class).single();

        if (total == 0L) {
            return PageResponse.<AdminCourseOversightView>builder()
                    .items(List.of())
                    .page(boundedPage)
                    .size(boundedSize)
                    .totalElements(0)
                    .totalPages(0)
                    .first(true)
                    .last(true)
                    .build();
        }

        String selectSql = """
                SELECT c.id,
                       c.teacher_id,
                       COALESCE(tp.display_name, 'أستاذ') AS teacher_display_name,
                       c.title,
                       c.slug,
                       c.grade_level,
                       c.status,
                       c.admin_suspended_at,
                       c.admin_suspend_reason,
                       (SELECT COUNT(*) FROM lessons l WHERE l.course_id = c.id AND l.deleted_at IS NULL) AS lessons_count,
                       (SELECT COUNT(*) FROM enrollments e
                        WHERE e.course_id = c.id AND e.status = 'ACTIVE'
                          AND (e.expires_at IS NULL OR e.expires_at > now())) AS active_enrollments_count,
                       c.created_at,
                       c.updated_at
                FROM courses c
                LEFT JOIN teacher_profiles tp ON tp.user_id = c.teacher_id
                """ + where + " ORDER BY c.updated_at DESC LIMIT :limit OFFSET :offset";

        var listSpec = jdbcClient.sql(selectSql);
        for (var e : params.entrySet()) {
            listSpec = listSpec.param(e.getKey(), e.getValue());
        }
        listSpec = listSpec.param("limit", boundedSize).param("offset", offset);

        List<AdminCourseOversightView> items = listSpec.query((rs, rowNum) -> {
            Timestamp suspTs = rs.getTimestamp("admin_suspended_at");
            Timestamp createdTs = rs.getTimestamp("created_at");
            Timestamp updatedTs = rs.getTimestamp("updated_at");
            return new AdminCourseOversightView(
                    rs.getObject("id", UUID.class),
                    rs.getObject("teacher_id", UUID.class),
                    rs.getString("teacher_display_name"),
                    rs.getString("title"),
                    rs.getString("slug"),
                    CourseGradeLevel.valueOf(rs.getString("grade_level")),
                    CourseStatus.valueOf(rs.getString("status")),
                    suspTs != null,
                    suspTs != null ? suspTs.toInstant() : null,
                    rs.getString("admin_suspend_reason"),
                    rs.getLong("lessons_count"),
                    rs.getLong("active_enrollments_count"),
                    createdTs != null ? createdTs.toInstant() : null,
                    updatedTs != null ? updatedTs.toInstant() : null
            );
        }).list();

        int totalPages = (int) Math.ceil((double) total / boundedSize);
        return PageResponse.<AdminCourseOversightView>builder()
                .items(items)
                .page(boundedPage)
                .size(boundedSize)
                .totalElements(total)
                .totalPages(totalPages)
                .first(boundedPage == 0)
                .last(boundedPage + 1 >= totalPages)
                .build();
    }

    @Transactional
    public AdminCourseOversightView emergencySuspendCourse(UUID courseId, String reason, AuthenticatedUser actor) {
        if (reason == null || reason.trim().length() < 5) {
            throw new BusinessException(ErrorCode.ADMIN_REASON_REQUIRED);
        }
        Course course = courseRepository.findById(courseId)
                .orElseThrow(() -> new BusinessException(ErrorCode.COURSE_NOT_FOUND));

        Instant now = Instant.now();
        boolean beforeSuspended = course.isAdminSuspended();
        course.emergencySuspend(actor.userId(), reason.trim(), now);
        Course saved = courseRepository.saveAndFlush(course);

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("teacherId", saved.getTeacherId().toString());
        meta.put("courseTitle", saved.getTitle());
        meta.put("workflowStatus", saved.getStatus().name());
        meta.put("beforeAdminSuspended", beforeSuspended);
        meta.put("afterAdminSuspended", true);
        meta.put("reason", reason.trim());
        String cid = CorrelationIdHolder.get();
        if (cid != null && !cid.isBlank()) {
            meta.put("correlationId", cid);
        }
        auditTrailPublisher.publishAs(
                actor.userId(),
                actor.role(),
                "ADMIN_COURSE_EMERGENCY_SUSPENDED",
                "COURSE",
                saved.getId().toString(),
                meta
        );
        eventPublisher.publishEvent(new CourseAdminGovernanceEvent(
                saved.getId(), saved.getTeacherId(), saved.getTitle(), true, reason.trim(), actor.userId(), now));
        log.warn("ADMIN_EVENT=COURSE_EMERGENCY_SUSPENDED actorId={} courseId={} teacherId={}",
                actor.userId(), saved.getId(), saved.getTeacherId());
        return loadSingleView(saved.getId());
    }

    @Transactional
    public AdminCourseOversightView restoreSuspendedCourse(UUID courseId, String reason, AuthenticatedUser actor) {
        if (reason == null || reason.trim().length() < 5) {
            throw new BusinessException(ErrorCode.ADMIN_REASON_REQUIRED);
        }
        Course course = courseRepository.findById(courseId)
                .orElseThrow(() -> new BusinessException(ErrorCode.COURSE_NOT_FOUND));

        Instant now = Instant.now();
        course.liftEmergencySuspension();
        Course saved = courseRepository.saveAndFlush(course);

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("teacherId", saved.getTeacherId().toString());
        meta.put("courseTitle", saved.getTitle());
        meta.put("workflowStatus", saved.getStatus().name());
        meta.put("beforeAdminSuspended", true);
        meta.put("afterAdminSuspended", false);
        meta.put("reason", reason.trim());
        String cid = CorrelationIdHolder.get();
        if (cid != null && !cid.isBlank()) {
            meta.put("correlationId", cid);
        }
        auditTrailPublisher.publishAs(
                actor.userId(),
                actor.role(),
                "ADMIN_COURSE_SUSPENSION_LIFTED",
                "COURSE",
                saved.getId().toString(),
                meta
        );
        eventPublisher.publishEvent(new CourseAdminGovernanceEvent(
                saved.getId(), saved.getTeacherId(), saved.getTitle(), false, reason.trim(), actor.userId(), now));
        log.info("ADMIN_EVENT=COURSE_SUSPENSION_LIFTED actorId={} courseId={} teacherId={}",
                actor.userId(), saved.getId(), saved.getTeacherId());
        return loadSingleView(saved.getId());
    }

    private AdminCourseOversightView loadSingleView(UUID courseId) {
        return jdbcClient.sql("""
                SELECT c.id,
                       c.teacher_id,
                       COALESCE(tp.display_name, 'أستاذ') AS teacher_display_name,
                       c.title,
                       c.slug,
                       c.grade_level,
                       c.status,
                       c.admin_suspended_at,
                       c.admin_suspend_reason,
                       (SELECT COUNT(*) FROM lessons l WHERE l.course_id = c.id AND l.deleted_at IS NULL) AS lessons_count,
                       (SELECT COUNT(*) FROM enrollments e
                        WHERE e.course_id = c.id AND e.status = 'ACTIVE'
                          AND (e.expires_at IS NULL OR e.expires_at > now())) AS active_enrollments_count,
                       c.created_at,
                       c.updated_at
                FROM courses c
                LEFT JOIN teacher_profiles tp ON tp.user_id = c.teacher_id
                WHERE c.id = :id
                """)
                .param("id", courseId)
                .query((rs, rowNum) -> {
                    Timestamp suspTs = rs.getTimestamp("admin_suspended_at");
                    Timestamp createdTs = rs.getTimestamp("created_at");
                    Timestamp updatedTs = rs.getTimestamp("updated_at");
                    return new AdminCourseOversightView(
                            rs.getObject("id", UUID.class),
                            rs.getObject("teacher_id", UUID.class),
                            rs.getString("teacher_display_name"),
                            rs.getString("title"),
                            rs.getString("slug"),
                            CourseGradeLevel.valueOf(rs.getString("grade_level")),
                            CourseStatus.valueOf(rs.getString("status")),
                            suspTs != null,
                            suspTs != null ? suspTs.toInstant() : null,
                            rs.getString("admin_suspend_reason"),
                            rs.getLong("lessons_count"),
                            rs.getLong("active_enrollments_count"),
                            createdTs != null ? createdTs.toInstant() : null,
                            updatedTs != null ? updatedTs.toInstant() : null
                    );
                }).single();
    }
}
