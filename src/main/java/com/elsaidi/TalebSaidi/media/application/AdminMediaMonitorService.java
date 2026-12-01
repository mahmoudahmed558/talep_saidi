package com.elsaidi.TalebSaidi.media.application;

import com.elsaidi.TalebSaidi.common.api.PageResponse;
import com.elsaidi.TalebSaidi.common.audit.AuditTrailPublisher;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.security.CorrelationIdHolder;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.media.api.AdminMediaAssetView;
import com.elsaidi.TalebSaidi.media.domain.VideoAsset;
import com.elsaidi.TalebSaidi.media.infrastructure.persistence.VideoAssetRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Super Admin media pipeline monitor & guarded reconciliation service (Wave 07 — ISS-01).
 *
 * <p><strong>Integrity invariant:</strong> Reconciliation queries the real {@link VideoProvider}
 * via {@link StaleVideoProcessingSafetyNet#reconcileSingleAsset(VideoAsset)} and NEVER fabricates
 * or forces a {@code READY} status.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminMediaMonitorService {

    public record MediaMonitorSummary(
            long uploadingCount,
            long processingCount,
            long readyCount,
            long failedCount,
            long staleCount
    ) {
    }

    private final VideoAssetRepository videoAssetRepository;
    private final StaleVideoProcessingSafetyNet safetyNet;
    private final JdbcClient jdbcClient;
    private final AuditTrailPublisher auditTrailPublisher;

    @Transactional(readOnly = true)
    public MediaMonitorSummary getSummary() {
        Instant staleCutoff = Instant.now().minus(Duration.ofMinutes(30));
        long uploading = countByStatus("UPLOADING");
        long processing = countByStatus("PROCESSING");
        long ready = countByStatus("READY");
        long failed = countByStatus("FAILED");
        Long stale = jdbcClient.sql("""
                SELECT COUNT(*)
                FROM video_assets
                WHERE status IN ('UPLOADING', 'PROCESSING')
                  AND updated_at < :cutoff
                """)
                .param("cutoff", Timestamp.from(staleCutoff))
                .query(Long.class)
                .single();
        return new MediaMonitorSummary(uploading, processing, ready, failed, stale != null ? stale : 0L);
    }

    @Transactional(readOnly = true)
    public PageResponse<AdminMediaAssetView> listVideoAssets(
            VideoProcessingStatus status,
            UUID teacherId,
            boolean staleOnly,
            String query,
            int page,
            int size) {
        int boundedPage = Math.max(0, page);
        int boundedSize = Math.max(1, Math.min(size, 100));
        int offset = boundedPage * boundedSize;

        StringBuilder where = new StringBuilder(" WHERE 1=1 ");
        Map<String, Object> params = new LinkedHashMap<>();

        if (status != null) {
            where.append(" AND v.status = :status ");
            params.put("status", status.name());
        }
        if (teacherId != null) {
            where.append(" AND v.teacher_id = :teacherId ");
            params.put("teacherId", teacherId);
        }
        if (staleOnly) {
            where.append(" AND v.status IN ('UPLOADING', 'PROCESSING') AND v.updated_at < :staleCutoff ");
            params.put("staleCutoff", Timestamp.from(Instant.now().minus(Duration.ofMinutes(30))));
        }
        if (query != null && !query.isBlank()) {
            where.append(" AND (LOWER(v.title) LIKE :q OR LOWER(COALESCE(tp.display_name, '')) LIKE :q OR LOWER(COALESCE(v.failure_reason, '')) LIKE :q) ");
            params.put("q", "%" + query.trim().toLowerCase(Locale.ROOT) + "%");
        }

        String countSql = """
                SELECT COUNT(*)
                FROM video_assets v
                LEFT JOIN teacher_profiles tp ON tp.user_id = v.teacher_id
                """ + where;
        var countSpec = jdbcClient.sql(countSql);
        for (var e : params.entrySet()) {
            countSpec = countSpec.param(e.getKey(), e.getValue());
        }
        long total = countSpec.query(Long.class).single();
        if (total == 0L) {
            return PageResponse.<AdminMediaAssetView>builder()
                    .items(List.of())
                    .page(boundedPage)
                    .size(boundedSize)
                    .totalElements(0)
                    .totalPages(0)
                    .first(true)
                    .last(true)
                    .build();
        }

        Instant now = Instant.now();
        String selectSql = """
                SELECT v.id,
                       v.teacher_id,
                       COALESCE(tp.display_name, 'أستاذ') AS teacher_display_name,
                       v.title,
                       v.provider,
                       v.status,
                       v.duration_sec,
                       v.failure_reason,
                       v.created_at,
                       v.updated_at
                FROM video_assets v
                LEFT JOIN teacher_profiles tp ON tp.user_id = v.teacher_id
                """ + where + " ORDER BY v.updated_at DESC LIMIT :limit OFFSET :offset";

        var listSpec = jdbcClient.sql(selectSql);
        for (var e : params.entrySet()) {
            listSpec = listSpec.param(e.getKey(), e.getValue());
        }
        listSpec = listSpec.param("limit", boundedSize).param("offset", offset);

        List<AdminMediaAssetView> items = listSpec.query((rs, rowNum) -> {
            VideoProcessingStatus st = VideoProcessingStatus.valueOf(rs.getString("status"));
            Timestamp createdTs = rs.getTimestamp("created_at");
            Timestamp updatedTs = rs.getTimestamp("updated_at");
            Instant created = createdTs != null ? createdTs.toInstant() : now;
            Instant updated = updatedTs != null ? updatedTs.toInstant() : created;
            long ageMin = Math.max(0L, Duration.between(updated, now).toMinutes());
            boolean stale = (st == VideoProcessingStatus.UPLOADING || st == VideoProcessingStatus.PROCESSING) && ageMin >= 30;
            Integer dur = rs.getObject("duration_sec", Integer.class);
            return new AdminMediaAssetView(
                    rs.getObject("id", UUID.class),
                    rs.getObject("teacher_id", UUID.class),
                    rs.getString("teacher_display_name"),
                    rs.getString("title"),
                    rs.getString("provider"),
                    st,
                    dur,
                    rs.getString("failure_reason"),
                    ageMin,
                    stale,
                    created,
                    updated
            );
        }).list();

        int totalPages = (int) Math.ceil((double) total / boundedSize);
        return PageResponse.<AdminMediaAssetView>builder()
                .items(items)
                .page(boundedPage)
                .size(boundedSize)
                .totalElements(total)
                .totalPages(totalPages)
                .first(boundedPage == 0)
                .last(boundedPage + 1 >= totalPages)
                .build();
    }

    /**
     * Triggers an honest provider-side status re-check on a video asset; NEVER forges {@code READY}.
     */
    @Transactional
    public AdminMediaAssetView reconcileVideoAsset(UUID assetId, String reason, AuthenticatedUser actor) {
        if (reason == null || reason.trim().length() < 5) {
            throw new BusinessException(ErrorCode.ADMIN_REASON_REQUIRED);
        }
        VideoAsset asset = videoAssetRepository.findById(assetId)
                .orElseThrow(() -> new BusinessException(ErrorCode.VIDEO_ASSET_NOT_FOUND));

        VideoProcessingStatus beforeStatus = asset.getStatus();
        if (beforeStatus == VideoProcessingStatus.UPLOADING || beforeStatus == VideoProcessingStatus.PROCESSING) {
            safetyNet.reconcileSingleAsset(asset);
        }

        VideoAsset refreshed = videoAssetRepository.findById(assetId).orElse(asset);
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("teacherId", refreshed.getTeacherId().toString());
        meta.put("beforeStatus", beforeStatus.name());
        meta.put("afterStatus", refreshed.getStatus().name());
        meta.put("reason", reason.trim());
        String cid = CorrelationIdHolder.get();
        if (cid != null && !cid.isBlank()) {
            meta.put("correlationId", cid);
        }
        auditTrailPublisher.publishAs(
                actor.userId(),
                actor.role(),
                "ADMIN_MEDIA_RECONCILE_TRIGGERED",
                "VIDEO_ASSET",
                refreshed.getId().toString(),
                meta
        );
        log.info("ADMIN_EVENT=MEDIA_RECONCILED actorId={} assetId={} before={} after={}",
                actor.userId(), refreshed.getId(), beforeStatus, refreshed.getStatus());

        Instant now = Instant.now();
        Instant updated = refreshed.getUpdatedAt() != null ? refreshed.getUpdatedAt() : now;
        long ageMin = Math.max(0L, Duration.between(updated, now).toMinutes());
        boolean stale = (refreshed.getStatus() == VideoProcessingStatus.UPLOADING
                || refreshed.getStatus() == VideoProcessingStatus.PROCESSING) && ageMin >= 30;
        String teacherName = jdbcClient.sql("SELECT COALESCE(display_name, 'أستاذ') FROM teacher_profiles WHERE user_id = :tid")
                .param("tid", refreshed.getTeacherId())
                .query(String.class)
                .optional()
                .orElse("أستاذ");
        return new AdminMediaAssetView(
                refreshed.getId(),
                refreshed.getTeacherId(),
                teacherName,
                refreshed.getTitle(),
                refreshed.getProvider(),
                refreshed.getStatus(),
                refreshed.getDurationSec(),
                refreshed.getFailureReason(),
                ageMin,
                stale,
                refreshed.getCreatedAt(),
                updated
        );
    }

    private long countByStatus(String status) {
        Long val = jdbcClient.sql("SELECT COUNT(*) FROM video_assets WHERE status = :st")
                .param("st", status)
                .query(Long.class)
                .single();
        return val != null ? val : 0L;
    }
}
