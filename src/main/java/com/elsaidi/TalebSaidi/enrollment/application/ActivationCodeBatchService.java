package com.elsaidi.TalebSaidi.enrollment.application;

import com.elsaidi.TalebSaidi.catalog.application.CourseCatalogGateway;
import com.elsaidi.TalebSaidi.catalog.application.CourseSummaryDto;
import com.elsaidi.TalebSaidi.catalog.domain.CourseStatus;
import com.elsaidi.TalebSaidi.common.audit.AuditTrailPublisher;
import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.common.security.PlatformRoles;
import com.elsaidi.TalebSaidi.common.security.TeacherScope;
import com.elsaidi.TalebSaidi.common.security.TenantDatabaseSessionHelper;
import com.elsaidi.TalebSaidi.enrollment.api.ActivationCodeBatchSummaryView;
import com.elsaidi.TalebSaidi.enrollment.api.ActivationCodeExportFormat;
import com.elsaidi.TalebSaidi.enrollment.api.CreateActivationCodeBatchRequest;
import com.elsaidi.TalebSaidi.enrollment.api.CreatedActivationCodeBatchView;
import com.elsaidi.TalebSaidi.enrollment.domain.ActivationCodeBatch;
import com.elsaidi.TalebSaidi.enrollment.domain.ActivationCodeGenerator;
import com.elsaidi.TalebSaidi.enrollment.domain.ActivationCodeHasher;
import com.elsaidi.TalebSaidi.enrollment.domain.ActivationCodeStatus;
import com.elsaidi.TalebSaidi.enrollment.infrastructure.ActivationCodeBatchRepository;
import com.elsaidi.TalebSaidi.enrollment.infrastructure.ActivationCodeRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Application service for teacher-owned activation code batch generation and read-only status inspection
 * (ENR-002, BR-02, BR-05).
 *
 * <p><strong>Security & Cryptographic Guarantees:</strong>
 * <ul>
 *   <li>Strictly restricted to the owning {@code TEACHER} (assistants/moderators cannot mint codes — BR-02).</li>
 *   <li>Each code has 80 bits of CSPRNG entropy (16 Crockford Base32 chars formatted {@code XXXX-XXXX-XXXX-XXXX}).</li>
 *   <li>Only keyed {@code HMAC-SHA256} digests ({@code CHAR(64)}) are stored in {@code activation_codes.code_hash}.</li>
 *   <li>Plaintext codes are returned ONCE in {@link CreatedActivationCodeBatchView}, never logged, never audited,
 *       and never retrievable again via subsequent GET endpoints.</li>
 * </ul>
 * </p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ActivationCodeBatchService {

    private static final String INSERT_CODE_SQL =
            "INSERT INTO activation_codes (batch_id, code_hash, status) VALUES (?, ?, 'NEW')";

    private final ActivationCodeBatchRepository batchRepository;
    private final ActivationCodeRepository codeRepository;
    private final CourseCatalogGateway courseCatalogGateway;
    private final TeacherScope teacherScope;
    private final TenantDatabaseSessionHelper tenantDbSessionHelper;
    private final AuditTrailPublisher auditTrailPublisher;
    private final AppProperties appProperties;
    private final JdbcTemplate jdbcTemplate;
    private final EphemeralActivationCodeExportStore exportStore;
    private final ActivationCodeSheetRenderer sheetRenderer;

    /**
     * Generates a new batch of cryptographically unique activation codes bound to a teacher's course.
     * Plaintext codes are returned ONCE and never stored or logged.
     */
    @Transactional
    public CreatedActivationCodeBatchView createBatch(CreateActivationCodeBatchRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        UUID teacherId = requireTeacherOwnerSpace();
        tenantDbSessionHelper.bindTransactionTenant(teacherId);

        int maxAllowed = Math.min(
                ActivationCodeGenerator.MAX_QUANTITY,
                Math.max(1, appProperties.getEnrollment().getMaxBatchQuantity()));
        if (request.quantity() == null || request.quantity() < ActivationCodeGenerator.MIN_QUANTITY || request.quantity() > maxAllowed) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED,
                    "Batch quantity must be between 1 and " + maxAllowed);
        }

        CourseSummaryDto course = courseCatalogGateway.findCourseSummary(request.courseId())
                .orElseThrow(() -> new BusinessException(ErrorCode.COURSE_NOT_FOUND, "Course not found"));

        if (!course.teacherId().equals(teacherId)) {
            throw new BusinessException(
                    ErrorCode.TENANT_ACCESS_DENIED,
                    "Cannot generate activation codes for another teacher's course");
        }

        if (course.status() == CourseStatus.ARCHIVED) {
            throw new BusinessException(
                    ErrorCode.COURSE_STATE_INVALID,
                    "Cannot generate activation codes for an archived course");
        }

        Instant now = Instant.now();
        ActivationCodeBatch batch = ActivationCodeBatch.create(
                teacherId,
                course.id(),
                request.quantity(),
                request.expiresAt(),
                request.note(),
                teacherId,
                now
        );
        ActivationCodeBatch savedBatch = batchRepository.saveAndFlush(batch);

        List<String> plaintextCodes = ActivationCodeGenerator.generateBatch(savedBatch.getQuantity());
        String hmacSecret = appProperties.getEnrollment().getActivationCodeHmacSecret();
        List<String> codeHashes = plaintextCodes.stream()
                .map(code -> ActivationCodeHasher.hash(code, hmacSecret))
                .toList();

        // Bulk JDBC batch insert avoids Hibernate IDENTITY N+1 inserts for batches up to 10,000 codes
        jdbcTemplate.batchUpdate(INSERT_CODE_SQL, codeHashes, 500, (ps, hash) -> {
            ps.setObject(1, savedBatch.getId());
            ps.setString(2, hash);
        });

        // Stage AES-256-GCM encrypted ephemeral file for one-time printable CSV/PDF export (ENR-004)
        exportStore.stage(savedBatch.getId(), teacherId, plaintextCodes, now);

        Map<String, Object> auditMeta = new LinkedHashMap<>();
        auditMeta.put("courseId", course.id().toString());
        auditMeta.put("quantity", savedBatch.getQuantity());
        if (savedBatch.getExpiresAt() != null) {
            auditMeta.put("expiresAt", savedBatch.getExpiresAt().toString());
        }
        if (savedBatch.getNote() != null) {
            auditMeta.put("note", savedBatch.getNote());
        }

        // Security invariant (ENR-002): NEVER include plaintext codes or hashes in audit metadata or logs
        auditTrailPublisher.publish(
                "ACTIVATION_BATCH_CREATED",
                "ACTIVATION_CODE_BATCH",
                savedBatch.getId().toString(),
                auditMeta);

        log.info("ENROLLMENT_EVENT=ACTIVATION_BATCH_CREATED batchId={} teacherId={} courseId={} quantity={} expiresAt={}",
                savedBatch.getId(), teacherId, course.id(), savedBatch.getQuantity(), savedBatch.getExpiresAt());

        return new CreatedActivationCodeBatchView(
                savedBatch.getId(),
                savedBatch.getTeacherId(),
                savedBatch.getCourseId(),
                course.title(),
                savedBatch.getQuantity(),
                savedBatch.getExpiresAt(),
                savedBatch.getNote(),
                savedBatch.getCreatedAt(),
                true,
                Collections.unmodifiableList(plaintextCodes)
        );
    }

    /**
     * Lists the teacher's activation code batches with status counts — NEVER exposing plaintext codes or hashes.
     */
    @Transactional(readOnly = true)
    public Page<ActivationCodeBatchSummaryView> listBatches(UUID courseIdOrNull, Pageable pageable) {
        UUID teacherId = requireTeacherOwnerSpace();
        tenantDbSessionHelper.bindTransactionTenant(teacherId);

        Page<ActivationCodeBatch> page;
        if (courseIdOrNull != null) {
            CourseSummaryDto course = courseCatalogGateway.findCourseSummary(courseIdOrNull)
                    .orElseThrow(() -> new BusinessException(ErrorCode.COURSE_NOT_FOUND, "Course not found"));
            if (!course.teacherId().equals(teacherId)) {
                throw new BusinessException(
                        ErrorCode.TENANT_ACCESS_DENIED,
                        "Cannot view activation batches for another teacher's course");
            }
            page = batchRepository.findAllByTeacherIdAndCourseIdOrderByCreatedAtDesc(teacherId, courseIdOrNull, pageable);
        } else {
            page = batchRepository.findAllByTeacherIdOrderByCreatedAtDesc(teacherId, pageable);
        }

        if (page.isEmpty()) {
            return new PageImpl<>(List.of(), pageable, 0);
        }

        Set<UUID> batchIds = page.getContent().stream().map(ActivationCodeBatch::getId).collect(Collectors.toSet());
        Set<UUID> courseIds = page.getContent().stream().map(ActivationCodeBatch::getCourseId).collect(Collectors.toSet());

        Map<UUID, CourseSummaryDto> coursesById = courseCatalogGateway.findCoursesSummary(courseIds);
        Map<UUID, Map<ActivationCodeStatus, Long>> countsByBatch = loadStatusCounts(batchIds);

        List<ActivationCodeBatchSummaryView> views = page.getContent().stream()
                .map(b -> toSummaryView(b, coursesById.get(b.getCourseId()), countsByBatch.getOrDefault(b.getId(), Map.of())))
                .toList();

        return new PageImpl<>(views, pageable, page.getTotalElements());
    }

    /**
     * Retrieves summary & status counts for a single teacher-owned batch — NEVER re-exposing plaintext codes.
     */
    @Transactional(readOnly = true)
    public ActivationCodeBatchSummaryView getBatch(UUID batchId) {
        Objects.requireNonNull(batchId, "batchId must not be null");
        UUID teacherId = requireTeacherOwnerSpace();
        tenantDbSessionHelper.bindTransactionTenant(teacherId);

        ActivationCodeBatch batch = batchRepository.findByIdAndTeacherId(batchId, teacherId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Activation code batch not found"));

        CourseSummaryDto course = courseCatalogGateway.findCourseSummary(batch.getCourseId()).orElse(null);
        Map<ActivationCodeStatus, Long> counts = loadStatusCounts(List.of(batch.getId()))
                .getOrDefault(batch.getId(), Map.of());

        return toSummaryView(batch, course, counts);
    }

    /**
     * One-time printable CSV/PDF export for a recently generated activation code batch (ENR-004).
     *
     * <p><strong>Security invariants:</strong>
     * <ul>
     *   <li>Strictly restricted to the owning {@code TEACHER} space (BR-02).</li>
     *   <li>Atomically consumes and destroys the AES-256-GCM encrypted temporary export file (burn-after-export).</li>
     *   <li>Subsequent export attempts or expired windows fail with {@code 410 GONE} ({@link ErrorCode#ACTIVATION_BATCH_EXPORT_EXPIRED}).</li>
     *   <li>Records an append-only {@code ACTIVATION_BATCH_EXPORTED} audit event without ever logging codes or hashes.</li>
     * </ul>
     * </p>
     */
    @Transactional
    public ExportedActivationCodeFile exportBatch(UUID batchId, ActivationCodeExportFormat format) {
        Objects.requireNonNull(batchId, "batchId must not be null");
        ActivationCodeExportFormat effectiveFormat = format != null ? format : ActivationCodeExportFormat.CSV;
        UUID teacherId = requireTeacherOwnerSpace();
        tenantDbSessionHelper.bindTransactionTenant(teacherId);

        ActivationCodeBatch batch = batchRepository.findByIdAndTeacherId(batchId, teacherId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Activation code batch not found"));

        List<String> plaintextCodes = exportStore.consume(batch.getId(), teacherId, Instant.now())
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.ACTIVATION_BATCH_EXPORT_EXPIRED,
                        "Activation code export window has expired or codes were already exported. Plaintext codes cannot be retrieved again"));

        CourseSummaryDto course = courseCatalogGateway.findCourseSummary(batch.getCourseId()).orElse(null);
        String courseTitle = course != null ? course.title() : "Course";

        return renderAndAuditExport(
                batch.getId(),
                teacherId,
                batch.getCourseId(),
                courseTitle,
                batch.getExpiresAt(),
                batch.getNote(),
                batch.getCreatedAt(),
                plaintextCodes,
                effectiveFormat,
                true
        );
    }

    /**
     * Atomically creates a new activation code batch AND immediately exports it as printable CSV/PDF (ENR-004).
     * Discards the temporary staging file immediately so codes can never be exported a second time.
     */
    @Transactional
    public ExportedActivationCodeFile createAndExportBatch(
            CreateActivationCodeBatchRequest request,
            ActivationCodeExportFormat format) {
        ActivationCodeExportFormat effectiveFormat = format != null ? format : ActivationCodeExportFormat.PDF;
        CreatedActivationCodeBatchView created = createBatch(request);

        // Burn immediately so the newly generated batch cannot be re-exported via /{batchId}/export
        exportStore.discard(created.id());

        return renderAndAuditExport(
                created.id(),
                created.teacherId(),
                created.courseId(),
                created.courseTitle(),
                created.expiresAt(),
                created.note(),
                created.createdAt(),
                created.codes(),
                effectiveFormat,
                true
        );
    }

    private ExportedActivationCodeFile renderAndAuditExport(
            UUID batchId,
            UUID teacherId,
            UUID courseId,
            String courseTitle,
            Instant expiresAt,
            String note,
            Instant createdAt,
            List<String> plaintextCodes,
            ActivationCodeExportFormat format,
            boolean oneTimeConsumed) {
        byte[] content = switch (format) {
            case CSV -> sheetRenderer.renderCsv(batchId, courseTitle, expiresAt, note, plaintextCodes);
            case PDF -> sheetRenderer.renderPdf(batchId, courseId, courseTitle, expiresAt, note, createdAt, plaintextCodes);
        };

        String filename = "activation-codes-" + batchId + "." + format.getExtension();

        Map<String, Object> auditMeta = new LinkedHashMap<>();
        auditMeta.put("courseId", courseId.toString());
        auditMeta.put("format", format.name());
        auditMeta.put("quantity", plaintextCodes.size());
        auditMeta.put("sizeBytes", content.length);
        auditMeta.put("oneTimeConsumed", oneTimeConsumed);

        // Security invariant (ENR-004): NEVER include plaintext codes, hashes, or file content in audit/logs
        auditTrailPublisher.publish(
                "ACTIVATION_BATCH_EXPORTED",
                "ACTIVATION_CODE_BATCH",
                batchId.toString(),
                auditMeta);

        log.info("ENROLLMENT_EVENT=ACTIVATION_BATCH_EXPORTED batchId={} teacherId={} courseId={} format={} quantity={} sizeBytes={}",
                batchId, teacherId, courseId, format.name(), plaintextCodes.size(), content.length);

        return new ExportedActivationCodeFile(
                batchId,
                format,
                filename,
                format.getContentType(),
                plaintextCodes.size(),
                content
        );
    }

    private UUID requireTeacherOwnerSpace() {
        AuthenticatedUser actor = teacherScope.currentAuthenticatedUser()
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        if (!PlatformRoles.TEACHER.equalsIgnoreCase(actor.role())) {
            throw new BusinessException(
                    ErrorCode.ACCESS_DENIED,
                    "Only the teacher space owner can generate or view activation code batches");
        }
        return teacherScope.requireEffectiveTeacherId();
    }

    private Map<UUID, Map<ActivationCodeStatus, Long>> loadStatusCounts(java.util.Collection<UUID> batchIds) {
        Map<UUID, Map<ActivationCodeStatus, Long>> result = new HashMap<>();
        for (Object[] row : codeRepository.countGroupedByBatchIdAndStatus(batchIds)) {
            UUID bId = (UUID) row[0];
            ActivationCodeStatus status = (ActivationCodeStatus) row[1];
            long count = ((Number) row[2]).longValue();
            result.computeIfAbsent(bId, k -> new EnumMap<>(ActivationCodeStatus.class)).put(status, count);
        }
        return result;
    }

    private ActivationCodeBatchSummaryView toSummaryView(
            ActivationCodeBatch batch,
            CourseSummaryDto course,
            Map<ActivationCodeStatus, Long> counts) {
        return new ActivationCodeBatchSummaryView(
                batch.getId(),
                batch.getTeacherId(),
                batch.getCourseId(),
                course != null ? course.title() : "Unknown Course",
                batch.getQuantity(),
                batch.getExpiresAt(),
                batch.getNote(),
                batch.getCreatedAt(),
                counts.getOrDefault(ActivationCodeStatus.NEW, 0L),
                counts.getOrDefault(ActivationCodeStatus.USED, 0L),
                counts.getOrDefault(ActivationCodeStatus.REVOKED, 0L)
        );
    }
}
