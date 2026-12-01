package com.elsaidi.TalebSaidi.enrollment.application;

import com.elsaidi.TalebSaidi.catalog.application.CourseCatalogGateway;
import com.elsaidi.TalebSaidi.catalog.application.CourseSummaryDto;
import com.elsaidi.TalebSaidi.common.api.PageResponse;
import com.elsaidi.TalebSaidi.common.audit.AuditTrailPublisher;
import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.security.CorrelationIdHolder;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.enrollment.api.AdminEnrollmentOversightDtos.AdminActivationBatchView;
import com.elsaidi.TalebSaidi.enrollment.api.AdminEnrollmentOversightDtos.AdminEnrollmentRowView;
import com.elsaidi.TalebSaidi.enrollment.api.AdminEnrollmentOversightDtos.ExceptionalGrantEnrollmentRequest;
import com.elsaidi.TalebSaidi.enrollment.api.AdminEnrollmentOversightDtos.InspectActivationCodeRequest;
import com.elsaidi.TalebSaidi.enrollment.api.AdminEnrollmentOversightDtos.InspectActivationCodeView;
import com.elsaidi.TalebSaidi.enrollment.api.EnrollmentStatusChangedEvent;
import com.elsaidi.TalebSaidi.enrollment.domain.ActivationCodeHasher;
import com.elsaidi.TalebSaidi.enrollment.domain.Enrollment;
import com.elsaidi.TalebSaidi.enrollment.domain.EnrollmentSource;
import com.elsaidi.TalebSaidi.enrollment.domain.EnrollmentStatus;
import com.elsaidi.TalebSaidi.enrollment.infrastructure.EnrollmentRepository;
import com.elsaidi.TalebSaidi.identity.api.UserAccountView;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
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
import java.util.Optional;
import java.util.UUID;

/**
 * Super Admin oversight service for activation code batches, hash-only code inspection (zero raw
 * code exposure), and audited exceptional enrollment grant/revocation without altering tenant
 * ownership (Wave 07 — ISS-01).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminEnrollmentOversightService {

    private final JdbcClient jdbcClient;
    private final EnrollmentRepository enrollmentRepository;
    private final CourseCatalogGateway courseCatalogGateway;
    private final UserLifecycleService userLifecycleService;
    private final AuditTrailPublisher auditTrailPublisher;
    private final ApplicationEventPublisher eventPublisher;
    private final AppProperties appProperties;

    @Transactional(readOnly = true)
    public PageResponse<AdminActivationBatchView> listActivationBatches(
            UUID teacherId,
            UUID courseId,
            int page,
            int size) {
        int boundedPage = Math.max(0, page);
        int boundedSize = Math.max(1, Math.min(size, 100));
        int offset = boundedPage * boundedSize;

        StringBuilder where = new StringBuilder(" WHERE 1=1 ");
        Map<String, Object> params = new LinkedHashMap<>();
        if (teacherId != null) {
            where.append(" AND b.teacher_id = :teacherId ");
            params.put("teacherId", teacherId);
        }
        if (courseId != null) {
            where.append(" AND b.course_id = :courseId ");
            params.put("courseId", courseId);
        }

        var countSpec = jdbcClient.sql("SELECT COUNT(*) FROM activation_code_batches b " + where);
        for (var e : params.entrySet()) {
            countSpec = countSpec.param(e.getKey(), e.getValue());
        }
        long total = countSpec.query(Long.class).single();
        if (total == 0L) {
            return PageResponse.<AdminActivationBatchView>builder()
                    .items(List.of()).page(boundedPage).size(boundedSize)
                    .totalElements(0).totalPages(0).first(true).last(true).build();
        }

        String selectSql = """
                SELECT b.id AS batch_id,
                       b.teacher_id,
                       COALESCE(tp.display_name, 'أستاذ') AS teacher_display_name,
                       b.course_id,
                       COALESCE(c.title, 'مقرر') AS course_title,
                       b.quantity,
                       (SELECT COUNT(*) FROM activation_codes ac WHERE ac.batch_id = b.id AND ac.status = 'USED') AS redeemed_count,
                       (SELECT COUNT(*) FROM activation_codes ac WHERE ac.batch_id = b.id AND ac.status = 'NEW') AS unused_count,
                       (SELECT COUNT(*) FROM activation_codes ac WHERE ac.batch_id = b.id AND ac.status = 'REVOKED') AS revoked_count,
                       b.note,
                       b.expires_at,
                       b.created_at
                FROM activation_code_batches b
                LEFT JOIN teacher_profiles tp ON tp.user_id = b.teacher_id
                LEFT JOIN courses c ON c.id = b.course_id
                """ + where + " ORDER BY b.created_at DESC LIMIT :limit OFFSET :offset";

        var listSpec = jdbcClient.sql(selectSql);
        for (var e : params.entrySet()) {
            listSpec = listSpec.param(e.getKey(), e.getValue());
        }
        listSpec = listSpec.param("limit", boundedSize).param("offset", offset);

        List<AdminActivationBatchView> items = listSpec.query((rs, rowNum) -> {
            Timestamp exp = rs.getTimestamp("expires_at");
            Timestamp created = rs.getTimestamp("created_at");
            return new AdminActivationBatchView(
                    rs.getObject("batch_id", UUID.class),
                    rs.getObject("teacher_id", UUID.class),
                    rs.getString("teacher_display_name"),
                    rs.getObject("course_id", UUID.class),
                    rs.getString("course_title"),
                    rs.getInt("quantity"),
                    rs.getLong("redeemed_count"),
                    rs.getLong("unused_count"),
                    rs.getLong("revoked_count"),
                    rs.getString("note"),
                    exp != null ? exp.toInstant() : null,
                    created != null ? created.toInstant() : null
            );
        }).list();

        int totalPages = (int) Math.ceil((double) total / boundedSize);
        return PageResponse.<AdminActivationBatchView>builder()
                .items(items).page(boundedPage).size(boundedSize)
                .totalElements(total).totalPages(totalPages)
                .first(boundedPage == 0).last(boundedPage + 1 >= totalPages).build();
    }

    /**
     * Inspects a single activation code strictly via its HMAC-SHA256 hash without returning raw
     * code text, full hash, or any other codes in the batch.
     */
    @Transactional
    public InspectActivationCodeView inspectActivationCode(
            InspectActivationCodeRequest request,
            AuthenticatedUser actor) {
        if (request.reason() == null || request.reason().trim().length() < 5) {
            throw new BusinessException(ErrorCode.ADMIN_REASON_REQUIRED);
        }
        String hmacSecret = appProperties.getEnrollment().getActivationCodeHmacSecret();
        String codeHash;
        try {
            codeHash = ActivationCodeHasher.hash(request.rawCode(), hmacSecret);
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(ErrorCode.ACTIVATION_CODE_INVALID, "Activation code format is invalid");
        }
        String fingerprintPrefix = codeHash.substring(0, 6);

        Optional<InspectActivationCodeView> foundOpt = jdbcClient.sql("""
                SELECT ac.status,
                       ac.batch_id,
                       ac.used_at,
                       b.teacher_id,
                       COALESCE(tp.display_name, 'أستاذ') AS teacher_display_name,
                       b.course_id,
                       COALESCE(c.title, 'مقرر') AS course_title,
                       b.expires_at,
                       u.phone AS redeemer_phone
                FROM activation_codes ac
                JOIN activation_code_batches b ON b.id = ac.batch_id
                LEFT JOIN teacher_profiles tp ON tp.user_id = b.teacher_id
                LEFT JOIN courses c ON c.id = b.course_id
                LEFT JOIN users u ON u.id = ac.used_by
                WHERE ac.code_hash = :codeHash
                """)
                .param("codeHash", codeHash)
                .query((rs, rowNum) -> {
                    Timestamp usedTs = rs.getTimestamp("used_at");
                    Timestamp expTs = rs.getTimestamp("expires_at");
                    return new InspectActivationCodeView(
                            true,
                            rs.getString("status"),
                            fingerprintPrefix,
                            rs.getObject("batch_id", UUID.class),
                            rs.getObject("teacher_id", UUID.class),
                            rs.getString("teacher_display_name"),
                            rs.getObject("course_id", UUID.class),
                            rs.getString("course_title"),
                            maskPhone(rs.getString("redeemer_phone")),
                            usedTs != null ? usedTs.toInstant() : null,
                            expTs != null ? expTs.toInstant() : null
                    );
                })
                .optional();

        InspectActivationCodeView result = foundOpt.orElse(new InspectActivationCodeView(
                false, "NOT_FOUND", fingerprintPrefix, null, null, null, null, null, null, null, null));

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("found", result.found());
        meta.put("status", result.status());
        meta.put("hashPrefix", fingerprintPrefix);
        if (result.batchId() != null) {
            meta.put("batchId", result.batchId().toString());
        }
        meta.put("reason", request.reason().trim());
        String cid = CorrelationIdHolder.get();
        if (cid != null && !cid.isBlank()) {
            meta.put("correlationId", cid);
        }
        auditTrailPublisher.publishAs(
                actor.userId(),
                actor.role(),
                "ADMIN_ACTIVATION_CODE_INSPECTED",
                "ACTIVATION_CODE",
                result.batchId() != null ? result.batchId().toString() : "HASH:" + fingerprintPrefix,
                meta
        );
        return result;
    }

    @Transactional(readOnly = true)
    public PageResponse<AdminEnrollmentRowView> listGlobalEnrollments(
            UUID teacherId,
            UUID courseId,
            EnrollmentStatus status,
            String query,
            int page,
            int size) {
        int boundedPage = Math.max(0, page);
        int boundedSize = Math.max(1, Math.min(size, 100));
        int offset = boundedPage * boundedSize;

        StringBuilder where = new StringBuilder(" WHERE 1=1 ");
        Map<String, Object> params = new LinkedHashMap<>();
        if (teacherId != null) {
            where.append(" AND c.teacher_id = :teacherId ");
            params.put("teacherId", teacherId);
        }
        if (courseId != null) {
            where.append(" AND e.course_id = :courseId ");
            params.put("courseId", courseId);
        }
        if (status != null) {
            where.append(" AND e.status = :status ");
            params.put("status", status.name());
        }
        if (query != null && !query.isBlank()) {
            where.append(" AND (LOWER(u.full_name) LIKE :q OR LOWER(c.title) LIKE :q OR u.phone LIKE :rawQ) ");
            params.put("q", "%" + query.trim().toLowerCase(Locale.ROOT) + "%");
            params.put("rawQ", "%" + query.trim().replaceAll("[^0-9]", "") + "%");
        }

        String fromJoin = """
                FROM enrollments e
                JOIN users u ON u.id = e.student_id
                JOIN courses c ON c.id = e.course_id
                LEFT JOIN teacher_profiles tp ON tp.user_id = c.teacher_id
                """;
        var countSpec = jdbcClient.sql("SELECT COUNT(*) " + fromJoin + where);
        for (var e : params.entrySet()) {
            countSpec = countSpec.param(e.getKey(), e.getValue());
        }
        long total = countSpec.query(Long.class).single();
        if (total == 0L) {
            return PageResponse.<AdminEnrollmentRowView>builder()
                    .items(List.of()).page(boundedPage).size(boundedSize)
                    .totalElements(0).totalPages(0).first(true).last(true).build();
        }

        String selectSql = """
                SELECT e.id AS enrollment_id,
                       e.student_id,
                       u.full_name AS student_name,
                       u.phone AS student_phone,
                       e.course_id,
                       c.title AS course_title,
                       c.teacher_id,
                       COALESCE(tp.display_name, 'أستاذ') AS teacher_display_name,
                       e.source,
                       e.status,
                       e.starts_at,
                       e.expires_at,
                       e.status_reason,
                       e.updated_at
                """ + fromJoin + where + " ORDER BY e.updated_at DESC LIMIT :limit OFFSET :offset";

        var listSpec = jdbcClient.sql(selectSql);
        for (var e : params.entrySet()) {
            listSpec = listSpec.param(e.getKey(), e.getValue());
        }
        listSpec = listSpec.param("limit", boundedSize).param("offset", offset);

        List<AdminEnrollmentRowView> items = listSpec.query((rs, rowNum) -> {
            Timestamp starts = rs.getTimestamp("starts_at");
            Timestamp expires = rs.getTimestamp("expires_at");
            Timestamp updated = rs.getTimestamp("updated_at");
            return new AdminEnrollmentRowView(
                    rs.getObject("enrollment_id", UUID.class),
                    rs.getObject("student_id", UUID.class),
                    rs.getString("student_name"),
                    maskPhone(rs.getString("student_phone")),
                    rs.getObject("course_id", UUID.class),
                    rs.getString("course_title"),
                    rs.getObject("teacher_id", UUID.class),
                    rs.getString("teacher_display_name"),
                    EnrollmentSource.valueOf(rs.getString("source")),
                    EnrollmentStatus.valueOf(rs.getString("status")),
                    starts != null ? starts.toInstant() : null,
                    expires != null ? expires.toInstant() : null,
                    rs.getString("status_reason"),
                    updated != null ? updated.toInstant() : null
            );
        }).list();

        int totalPages = (int) Math.ceil((double) total / boundedSize);
        return PageResponse.<AdminEnrollmentRowView>builder()
                .items(items).page(boundedPage).size(boundedSize)
                .totalElements(total).totalPages(totalPages)
                .first(boundedPage == 0).last(boundedPage + 1 >= totalPages).build();
    }

    @Transactional
    public AdminEnrollmentRowView exceptionalGrantEnrollment(
            ExceptionalGrantEnrollmentRequest request,
            AuthenticatedUser actor) {
        if (request.reason() == null || request.reason().trim().length() < 5) {
            throw new BusinessException(ErrorCode.ADMIN_REASON_REQUIRED);
        }
        UserAccountView student = userLifecycleService.getById(request.studentId());
        if (student.role() != UserRole.STUDENT) {
            throw new BusinessException(ErrorCode.ENROLLMENT_TARGET_NOT_STUDENT);
        }
        CourseSummaryDto course = courseCatalogGateway.findCourseSummary(request.courseId())
                .orElseThrow(() -> new BusinessException(ErrorCode.COURSE_NOT_FOUND));

        Instant now = Instant.now();
        Optional<Enrollment> existingOpt = enrollmentRepository.findByStudentIdAndCourseId(
                request.studentId(), request.courseId());
        EnrollmentStatus beforeStatus = existingOpt.map(Enrollment::getStatus).orElse(null);

        Enrollment enrollment;
        if (existingOpt.isPresent()) {
            enrollment = existingOpt.get();
            enrollment.regrantManual(now, request.expiresAt(), "[ADMIN] " + request.reason().trim(), actor.userId(), now);
        } else {
            enrollment = Enrollment.create(request.studentId(), request.courseId(), EnrollmentSource.MANUAL, now, request.expiresAt());
            enrollment.regrantManual(now, request.expiresAt(), "[ADMIN] " + request.reason().trim(), actor.userId(), now);
        }
        Enrollment saved = enrollmentRepository.saveAndFlush(enrollment);

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("teacherId", course.teacherId().toString());
        meta.put("courseId", course.id().toString());
        meta.put("studentId", student.id().toString());
        meta.put("beforeStatus", beforeStatus != null ? beforeStatus.name() : "NONE");
        meta.put("afterStatus", saved.getStatus().name());
        meta.put("reason", request.reason().trim());
        String cid = CorrelationIdHolder.get();
        if (cid != null && !cid.isBlank()) {
            meta.put("correlationId", cid);
        }
        auditTrailPublisher.publishAs(
                actor.userId(), actor.role(),
                "ADMIN_EXCEPTIONAL_ENROLLMENT_GRANTED",
                "ENROLLMENT", saved.getId().toString(), meta);

        eventPublisher.publishEvent(new EnrollmentStatusChangedEvent(
                saved.getId(), student.id(), course.id(), course.title(), course.teacherId(),
                EnrollmentStatusChangedEvent.Action.GRANTED,
                beforeStatus, saved.getStatus(), request.reason().trim(), actor.userId(), now
        ));
        return loadSingleEnrollmentView(saved.getId());
    }

    @Transactional
    public AdminEnrollmentRowView exceptionalRevokeEnrollment(
            UUID enrollmentId,
            String reason,
            AuthenticatedUser actor) {
        if (reason == null || reason.trim().length() < 5) {
            throw new BusinessException(ErrorCode.ADMIN_REASON_REQUIRED);
        }
        Enrollment enrollment = enrollmentRepository.findById(enrollmentId)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Enrollment not found"));
        CourseSummaryDto course = courseCatalogGateway.findCourseSummary(enrollment.getCourseId())
                .orElseThrow(() -> new BusinessException(ErrorCode.COURSE_NOT_FOUND));

        EnrollmentStatus beforeStatus = enrollment.getStatus();
        Instant now = Instant.now();
        enrollment.revoke("[ADMIN] " + reason.trim(), actor.userId(), now);
        Enrollment saved = enrollmentRepository.saveAndFlush(enrollment);

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("teacherId", course.teacherId().toString());
        meta.put("courseId", course.id().toString());
        meta.put("studentId", saved.getStudentId().toString());
        meta.put("beforeStatus", beforeStatus.name());
        meta.put("afterStatus", saved.getStatus().name());
        meta.put("reason", reason.trim());
        String cid = CorrelationIdHolder.get();
        if (cid != null && !cid.isBlank()) {
            meta.put("correlationId", cid);
        }
        auditTrailPublisher.publishAs(
                actor.userId(), actor.role(),
                "ADMIN_EXCEPTIONAL_ENROLLMENT_REVOKED",
                "ENROLLMENT", saved.getId().toString(), meta);

        eventPublisher.publishEvent(new EnrollmentStatusChangedEvent(
                saved.getId(), saved.getStudentId(), course.id(), course.title(), course.teacherId(),
                EnrollmentStatusChangedEvent.Action.REVOKED,
                beforeStatus, saved.getStatus(), reason.trim(), actor.userId(), now
        ));
        return loadSingleEnrollmentView(saved.getId());
    }

    private AdminEnrollmentRowView loadSingleEnrollmentView(UUID enrollmentId) {
        return jdbcClient.sql("""
                SELECT e.id AS enrollment_id,
                       e.student_id,
                       u.full_name AS student_name,
                       u.phone AS student_phone,
                       e.course_id,
                       c.title AS course_title,
                       c.teacher_id,
                       COALESCE(tp.display_name, 'أستاذ') AS teacher_display_name,
                       e.source,
                       e.status,
                       e.starts_at,
                       e.expires_at,
                       e.status_reason,
                       e.updated_at
                FROM enrollments e
                JOIN users u ON u.id = e.student_id
                JOIN courses c ON c.id = e.course_id
                LEFT JOIN teacher_profiles tp ON tp.user_id = c.teacher_id
                WHERE e.id = :id
                """)
                .param("id", enrollmentId)
                .query((rs, rowNum) -> {
                    Timestamp starts = rs.getTimestamp("starts_at");
                    Timestamp expires = rs.getTimestamp("expires_at");
                    Timestamp updated = rs.getTimestamp("updated_at");
                    return new AdminEnrollmentRowView(
                            rs.getObject("enrollment_id", UUID.class),
                            rs.getObject("student_id", UUID.class),
                            rs.getString("student_name"),
                            maskPhone(rs.getString("student_phone")),
                            rs.getObject("course_id", UUID.class),
                            rs.getString("course_title"),
                            rs.getObject("teacher_id", UUID.class),
                            rs.getString("teacher_display_name"),
                            EnrollmentSource.valueOf(rs.getString("source")),
                            EnrollmentStatus.valueOf(rs.getString("status")),
                            starts != null ? starts.toInstant() : null,
                            expires != null ? expires.toInstant() : null,
                            rs.getString("status_reason"),
                            updated != null ? updated.toInstant() : null
                    );
                }).single();
    }

    private static String maskPhone(String phone) {
        if (phone == null || phone.isBlank()) {
            return null;
        }
        String t = phone.trim();
        if (t.length() <= 6) {
            return "****";
        }
        return t.substring(0, 3) + "****" + t.substring(t.length() - 3);
    }
}
