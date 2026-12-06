package com.elsaidi.TalebSaidi.platform.application;

import com.elsaidi.TalebSaidi.common.audit.AuditTrailPublisher;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.notification.application.NotificationService;
import com.elsaidi.TalebSaidi.notification.domain.NotificationType;
import com.elsaidi.TalebSaidi.platform.api.AdminBroadcastDtos.AdminBroadcastView;
import com.elsaidi.TalebSaidi.platform.api.AdminBroadcastDtos.BroadcastPreviewRequest;
import com.elsaidi.TalebSaidi.platform.api.AdminBroadcastDtos.BroadcastPreviewView;
import com.elsaidi.TalebSaidi.platform.api.AdminBroadcastDtos.CreateBroadcastRequest;
import com.elsaidi.TalebSaidi.platform.api.AdminBroadcastDtos.PublicSystemBannerView;
import com.elsaidi.TalebSaidi.platform.domain.AdminBroadcast;
import com.elsaidi.TalebSaidi.platform.infrastructure.AdminBroadcastRepository;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Super Admin Broadcast Campaigns and Global System Banners Service (Wave 07 — ISS-01).
 *
 * <p>Architectural guarantees:
 * <ul>
 *   <li>Audience targeting & recipient count preview before sending.</li>
 *   <li>Strict idempotency via {@code Idempotency-Key} header or body field (zero duplicate campaigns).</li>
 *   <li>Non-blocking background delivery on Java 21 virtual threads dispatched strictly after DB commit.</li>
 *   <li>Exact-once per-user delivery ledger ({@code admin_broadcast_deliveries}) supporting safe retries.</li>
 *   <li>Scheduling, expiration, cancellation, and full audit logging with mandatory admin reason.</li>
 * </ul></p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminBroadcastService {

    private static final int MAX_PAGE_SIZE = 50;
    private static final int DELIVERY_BATCH_SIZE = 500;

    private final AdminBroadcastRepository broadcastRepository;
    private final JdbcClient jdbcClient;
    private final NotificationService notificationService;
    private final AuditTrailPublisher auditTrailPublisher;
    private final PlatformTransactionManager transactionManager;

    private final ExecutorService asyncDeliveryExecutor = Executors.newVirtualThreadPerTaskExecutor();

    @PreDestroy
    public void shutdownExecutor() {
        asyncDeliveryExecutor.shutdownNow();
    }

    @Transactional(readOnly = true)
    public BroadcastPreviewView previewAudience(BroadcastPreviewRequest request) {
        validateAudienceCriteria(request.audienceType(), request.targetGrade(), request.targetTeacherId());
        String normalizedGrade = normalizeGrade(request.targetGrade());
        long count = countEligibleRecipients(request.audienceType(), normalizedGrade, request.targetTeacherId());
        return new BroadcastPreviewView(
                request.audienceType(),
                normalizedGrade,
                request.targetTeacherId(),
                count,
                describeAudienceAr(request.audienceType(), normalizedGrade)
        );
    }

    public AdminBroadcastView createBroadcast(
            CreateBroadcastRequest request,
            String headerIdempotencyKey,
            UUID actorId) {
        String resolvedKey = resolveIdempotencyKey(headerIdempotencyKey, request.idempotencyKey());
        validateAudienceCriteria(request.audienceType(), request.targetGrade(), request.targetTeacherId());
        String normalizedGrade = normalizeGrade(request.targetGrade());

        Optional<AdminBroadcast> existing = broadcastRepository.findByIdempotencyKey(resolvedKey);
        if (existing.isPresent()) {
            return toView(existing.get(), true);
        }

        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            AdminBroadcast saved = tx.execute(status -> {
                if (broadcastRepository.findByIdempotencyKey(resolvedKey).isPresent()) {
                    return null;
                }

                int estimated = (int) Math.min(
                        Integer.MAX_VALUE,
                        countEligibleRecipients(request.audienceType(), normalizedGrade, request.targetTeacherId())
                );

                Instant now = Instant.now();
                AdminBroadcast broadcast = AdminBroadcast.create(
                        resolvedKey,
                        request.title(),
                        request.body(),
                        request.audienceType(),
                        normalizedGrade,
                        request.targetTeacherId(),
                        Boolean.TRUE.equals(request.showAsBanner()),
                        request.bannerSeverity(),
                        request.scheduledAt(),
                        request.expiresAt(),
                        estimated,
                        request.reason(),
                        actorId,
                        now
                );

                AdminBroadcast persisted = broadcastRepository.saveAndFlush(broadcast);

                Map<String, Object> auditMeta = new LinkedHashMap<>();
                auditMeta.put("idempotencyKey", persisted.getIdempotencyKey());
                auditMeta.put("audienceType", persisted.getAudienceType().name());
                auditMeta.put("estimatedRecipients", persisted.getEstimatedRecipients());
                auditMeta.put("showAsBanner", persisted.isShowAsBanner());
                auditMeta.put("status", persisted.getStatus().name());
                auditMeta.put("reason", persisted.getReason());
                auditTrailPublisher.publish("ADMIN_BROADCAST_CREATED", "ADMIN_BROADCAST", persisted.getId().toString(), auditMeta);

                if (persisted.getStatus() == AdminBroadcast.BroadcastStatus.QUEUED) {
                    scheduleAsyncDeliveryAfterCommit(persisted.getId());
                }
                return persisted;
            });

            if (saved != null) {
                return toView(saved, false);
            }
            return broadcastRepository.findByIdempotencyKey(resolvedKey)
                    .map(found -> toView(found, true))
                    .orElseThrow(() -> new BusinessException(ErrorCode.BROADCAST_NOT_FOUND));
        } catch (DataIntegrityViolationException ex) {
            return broadcastRepository.findByIdempotencyKey(resolvedKey)
                    .map(found -> toView(found, true))
                    .orElseThrow(() -> ex);
        }
    }

    @Transactional(readOnly = true)
    public Page<AdminBroadcastView> listBroadcasts(int page, int size) {
        int boundedPage = Math.max(0, page);
        int boundedSize = Math.max(1, Math.min(size, MAX_PAGE_SIZE));
        Pageable pageable = PageRequest.of(boundedPage, boundedSize);
        return broadcastRepository.findAllByOrderByCreatedAtDesc(pageable)
                .map(b -> toView(b, false));
    }

    @Transactional(readOnly = true)
    public AdminBroadcastView getBroadcast(UUID broadcastId) {
        AdminBroadcast broadcast = broadcastRepository.findById(broadcastId)
                .orElseThrow(() -> new BusinessException(ErrorCode.BROADCAST_NOT_FOUND));
        return toView(broadcast, false);
    }

    @Transactional
    public AdminBroadcastView cancelBroadcast(UUID broadcastId, String reason, UUID actorId) {
        if (reason == null || reason.trim().length() < 5) {
            throw new BusinessException(ErrorCode.ADMIN_REASON_REQUIRED);
        }
        AdminBroadcast broadcast = broadcastRepository.findById(broadcastId)
                .orElseThrow(() -> new BusinessException(ErrorCode.BROADCAST_NOT_FOUND));
        String beforeStatus = broadcast.getStatus().name();
        broadcast.cancel(actorId, Instant.now());
        AdminBroadcast saved = broadcastRepository.saveAndFlush(broadcast);

        auditTrailPublisher.publish(
                "ADMIN_BROADCAST_CANCELLED",
                "ADMIN_BROADCAST",
                saved.getId().toString(),
                Map.of(
                        "beforeStatus", beforeStatus,
                        "afterStatus", saved.getStatus().name(),
                        "reason", reason.trim()
                )
        );
        return toView(saved, false);
    }

    @Transactional
    public AdminBroadcastView retryBroadcast(UUID broadcastId, String reason, UUID actorId) {
        if (reason == null || reason.trim().length() < 5) {
            throw new BusinessException(ErrorCode.ADMIN_REASON_REQUIRED);
        }
        AdminBroadcast broadcast = broadcastRepository.findById(broadcastId)
                .orElseThrow(() -> new BusinessException(ErrorCode.BROADCAST_NOT_FOUND));
        String beforeStatus = broadcast.getStatus().name();
        broadcast.queueForRetry();
        AdminBroadcast saved = broadcastRepository.saveAndFlush(broadcast);

        auditTrailPublisher.publish(
                "ADMIN_BROADCAST_RETRIED",
                "ADMIN_BROADCAST",
                saved.getId().toString(),
                Map.of(
                        "beforeStatus", beforeStatus,
                        "retryCount", saved.getRetryCount(),
                        "reason", reason.trim()
                )
        );
        scheduleAsyncDeliveryAfterCommit(saved.getId());
        return toView(saved, false);
    }

    @Transactional(readOnly = true)
    public List<PublicSystemBannerView> listActivePublicBanners() {
        return broadcastRepository.findActiveBanners(Instant.now()).stream()
                .map(b -> new PublicSystemBannerView(
                        b.getId(),
                        b.getTitle(),
                        b.getBody(),
                        b.getBannerSeverity(),
                        b.getAudienceType(),
                        b.getTargetGrade(),
                        b.getExpiresAt(),
                        b.getCreatedAt()
                ))
                .toList();
    }

    @Scheduled(fixedDelay = 30_000)
    public void processScheduledAndExpiredBroadcasts() {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        List<UUID> dueIds = tx.execute(status -> {
            Instant now = Instant.now();
            List<AdminBroadcast> expired = broadcastRepository.findExpired(now);
            for (AdminBroadcast b : expired) {
                b.expire();
                broadcastRepository.save(b);
            }
            List<AdminBroadcast> due = broadcastRepository.findDueScheduled(AdminBroadcast.BroadcastStatus.SCHEDULED, now);
            return due.stream().map(b -> {
                b.markProcessing();
                broadcastRepository.save(b);
                return b.getId();
            }).toList();
        });

        if (dueIds != null) {
            for (UUID id : dueIds) {
                asyncDeliveryExecutor.submit(() -> deliverBroadcastSafely(id));
            }
        }
    }

    private void scheduleAsyncDeliveryAfterCommit(UUID broadcastId) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    asyncDeliveryExecutor.submit(() -> deliverBroadcastSafely(broadcastId));
                }
            });
        } else {
            asyncDeliveryExecutor.submit(() -> deliverBroadcastSafely(broadcastId));
        }
    }

    void deliverBroadcastSafely(UUID broadcastId) {
        try {
            deliverBroadcast(broadcastId);
        } catch (Exception ex) {
            log.error("Unhandled error delivering admin broadcast {}", broadcastId, ex);
            TransactionTemplate tx = new TransactionTemplate(transactionManager);
            tx.executeWithoutResult(status -> broadcastRepository.findById(broadcastId).ifPresent(b -> {
                if (b.getStatus() != AdminBroadcast.BroadcastStatus.CANCELLED
                        && b.getStatus() != AdminBroadcast.BroadcastStatus.EXPIRED) {
                    b.recordDeliveryProgress(b.getDeliveredCount(), Math.max(1, b.getFailedCount()),
                            truncateError(ex.getMessage()), Instant.now());
                    broadcastRepository.save(b);
                }
            }));
        }
    }

    private void deliverBroadcast(UUID broadcastId) {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        AdminBroadcast snapshot = tx.execute(status -> {
            AdminBroadcast b = broadcastRepository.findById(broadcastId).orElse(null);
            if (b == null
                    || b.getStatus() == AdminBroadcast.BroadcastStatus.CANCELLED
                    || b.getStatus() == AdminBroadcast.BroadcastStatus.EXPIRED) {
                return null;
            }
            if (b.getExpiresAt() != null && !b.getExpiresAt().isAfter(Instant.now())) {
                b.expire();
                broadcastRepository.save(b);
                return null;
            }
            b.markProcessing();
            return broadcastRepository.saveAndFlush(b);
        });

        if (snapshot == null) {
            return;
        }

        int offset = 0;
        int failedInRun = 0;
        String lastError = null;
        while (true) {
            AdminBroadcast.BroadcastStatus liveStatus = tx.execute(status ->
                    broadcastRepository.findById(broadcastId).map(AdminBroadcast::getStatus).orElse(null));
            if (liveStatus == null
                    || liveStatus == AdminBroadcast.BroadcastStatus.CANCELLED
                    || liveStatus == AdminBroadcast.BroadcastStatus.EXPIRED) {
                return;
            }

            List<UUID> recipientBatch = fetchEligibleRecipientBatch(
                    snapshot.getAudienceType(),
                    snapshot.getTargetGrade(),
                    snapshot.getTargetTeacherId(),
                    DELIVERY_BATCH_SIZE,
                    offset
            );
            if (recipientBatch.isEmpty()) {
                break;
            }

            for (UUID userId : recipientBatch) {
                try {
                    tx.executeWithoutResult(status -> deliverToSingleRecipient(snapshot, userId));
                } catch (Exception ex) {
                    failedInRun++;
                    lastError = truncateError(ex.getMessage());
                    log.warn("Failed delivering broadcast {} to user {}: {}", broadcastId, userId, lastError);
                }
            }

            offset += recipientBatch.size();
            if (recipientBatch.size() < DELIVERY_BATCH_SIZE) {
                break;
            }
        }

        int finalFailed = failedInRun;
        String finalError = lastError;
        tx.executeWithoutResult(status -> broadcastRepository.findById(broadcastId).ifPresent(b -> {
            if (b.getStatus() == AdminBroadcast.BroadcastStatus.CANCELLED
                    || b.getStatus() == AdminBroadcast.BroadcastStatus.EXPIRED) {
                return;
            }
            int delivered = jdbcClient.sql(
                            "SELECT COUNT(*) FROM admin_broadcast_deliveries WHERE broadcast_id = :bid")
                    .param("bid", broadcastId)
                    .query(Integer.class)
                    .single();
            b.recordDeliveryProgress(delivered, finalFailed, finalError, Instant.now());
            broadcastRepository.save(b);
        }));
    }

    private void deliverToSingleRecipient(AdminBroadcast broadcast, UUID userId) {
        int inserted = jdbcClient.sql("""
                INSERT INTO admin_broadcast_deliveries (broadcast_id, user_id, delivered_at)
                VALUES (:bid, :uid, :now)
                ON CONFLICT (broadcast_id, user_id) DO NOTHING
                """)
                .param("bid", broadcast.getId())
                .param("uid", userId)
                .param("now", java.sql.Timestamp.from(Instant.now()))
                .update();

        if (inserted > 0) {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("broadcastId", broadcast.getId().toString());
            payload.put("audienceType", broadcast.getAudienceType().name());
            payload.put("severity", broadcast.getBannerSeverity().name());
            payload.put("showAsBanner", broadcast.isShowAsBanner());
            notificationService.createNotification(
                    userId,
                    NotificationType.SYSTEM_ANNOUNCEMENT,
                    broadcast.getTitle(),
                    broadcast.getBody(),
                    payload
            );
        }
    }

    private long countEligibleRecipients(
            AdminBroadcast.AudienceType audienceType,
            String targetGrade,
            UUID targetTeacherId) {
        return switch (audienceType) {
            case ALL_USERS -> jdbcClient.sql("SELECT COUNT(*) FROM users WHERE status = 'ACTIVE'")
                    .query(Long.class).single();
            case ALL_STUDENTS -> jdbcClient.sql("SELECT COUNT(*) FROM users WHERE status = 'ACTIVE' AND role = 'STUDENT'")
                    .query(Long.class).single();
            case STUDENTS_BY_GRADE -> jdbcClient.sql("""
                    SELECT COUNT(*) FROM users u
                    JOIN student_profiles sp ON sp.user_id = u.id
                    WHERE u.status = 'ACTIVE' AND u.role = 'STUDENT' AND sp.grade_level = :grade
                    """)
                    .param("grade", targetGrade)
                    .query(Long.class).single();
            case ALL_TEACHERS -> jdbcClient.sql("SELECT COUNT(*) FROM users WHERE status = 'ACTIVE' AND role = 'TEACHER'")
                    .query(Long.class).single();
            case ALL_MODERATORS -> jdbcClient.sql("SELECT COUNT(*) FROM users WHERE status = 'ACTIVE' AND role = 'MODERATOR'")
                    .query(Long.class).single();
            case TEACHER_SPACE_STUDENTS -> jdbcClient.sql("""
                    SELECT COUNT(DISTINCT u.id) FROM users u
                    JOIN enrollments e ON e.student_id = u.id
                    WHERE u.status = 'ACTIVE'
                      AND u.role = 'STUDENT'
                      AND e.teacher_id = :teacherId
                      AND e.status = 'ACTIVE'
                    """)
                    .param("teacherId", targetTeacherId)
                    .query(Long.class).single();
        };
    }

    private List<UUID> fetchEligibleRecipientBatch(
            AdminBroadcast.AudienceType audienceType,
            String targetGrade,
            UUID targetTeacherId,
            int limit,
            int offset) {
        return switch (audienceType) {
            case ALL_USERS -> jdbcClient.sql("""
                    SELECT id FROM users WHERE status = 'ACTIVE'
                    ORDER BY id ASC LIMIT :limit OFFSET :offset
                    """)
                    .param("limit", limit).param("offset", offset)
                    .query(UUID.class).list();
            case ALL_STUDENTS -> jdbcClient.sql("""
                    SELECT id FROM users WHERE status = 'ACTIVE' AND role = 'STUDENT'
                    ORDER BY id ASC LIMIT :limit OFFSET :offset
                    """)
                    .param("limit", limit).param("offset", offset)
                    .query(UUID.class).list();
            case STUDENTS_BY_GRADE -> jdbcClient.sql("""
                    SELECT u.id FROM users u
                    JOIN student_profiles sp ON sp.user_id = u.id
                    WHERE u.status = 'ACTIVE' AND u.role = 'STUDENT' AND sp.grade_level = :grade
                    ORDER BY u.id ASC LIMIT :limit OFFSET :offset
                    """)
                    .param("grade", targetGrade).param("limit", limit).param("offset", offset)
                    .query(UUID.class).list();
            case ALL_TEACHERS -> jdbcClient.sql("""
                    SELECT id FROM users WHERE status = 'ACTIVE' AND role = 'TEACHER'
                    ORDER BY id ASC LIMIT :limit OFFSET :offset
                    """)
                    .param("limit", limit).param("offset", offset)
                    .query(UUID.class).list();
            case ALL_MODERATORS -> jdbcClient.sql("""
                    SELECT id FROM users WHERE status = 'ACTIVE' AND role = 'MODERATOR'
                    ORDER BY id ASC LIMIT :limit OFFSET :offset
                    """)
                    .param("limit", limit).param("offset", offset)
                    .query(UUID.class).list();
            case TEACHER_SPACE_STUDENTS -> jdbcClient.sql("""
                    SELECT DISTINCT u.id FROM users u
                    JOIN enrollments e ON e.student_id = u.id
                    WHERE u.status = 'ACTIVE'
                      AND u.role = 'STUDENT'
                      AND e.teacher_id = :teacherId
                      AND e.status = 'ACTIVE'
                    ORDER BY u.id ASC LIMIT :limit OFFSET :offset
                    """)
                    .param("teacherId", targetTeacherId).param("limit", limit).param("offset", offset)
                    .query(UUID.class).list();
        };
    }

    private void validateAudienceCriteria(
            AdminBroadcast.AudienceType audienceType,
            String targetGrade,
            UUID targetTeacherId) {
        if (audienceType == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "audienceType is required");
        }
        if (audienceType == AdminBroadcast.AudienceType.STUDENTS_BY_GRADE
                && (targetGrade == null || targetGrade.isBlank())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "targetGrade is required for STUDENTS_BY_GRADE");
        }
        if (audienceType == AdminBroadcast.AudienceType.TEACHER_SPACE_STUDENTS && targetTeacherId == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "targetTeacherId is required for TEACHER_SPACE_STUDENTS");
        }
    }

    private String resolveIdempotencyKey(String headerKey, String bodyKey) {
        String candidate = (headerKey != null && !headerKey.isBlank()) ? headerKey : bodyKey;
        if (candidate == null || candidate.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Idempotency-Key header or idempotencyKey field is required");
        }
        return candidate.trim();
    }

    private String normalizeGrade(String grade) {
        return (grade != null && !grade.isBlank()) ? grade.trim().toUpperCase() : null;
    }

    private String describeAudienceAr(AdminBroadcast.AudienceType type, String grade) {
        return switch (type) {
            case ALL_USERS -> "جميع المستخدمين النشطين على المنصة";
            case ALL_STUDENTS -> "جميع الطلاب النشطين";
            case STUDENTS_BY_GRADE -> "طلاب الصف (" + grade + ")";
            case ALL_TEACHERS -> "جميع الأساتذة النشطين";
            case ALL_MODERATORS -> "جميع المشرفين والمساعدين النشطين";
            case TEACHER_SPACE_STUDENTS -> "طلاب مساحة الأستاذ المحدد";
        };
    }

    private String truncateError(String msg) {
        if (msg == null) return "Unknown delivery error";
        return msg.length() <= 500 ? msg : msg.substring(0, 500);
    }

    private AdminBroadcastView toView(AdminBroadcast b, boolean idempotentReplay) {
        return new AdminBroadcastView(
                b.getId(),
                b.getIdempotencyKey(),
                b.getTitle(),
                b.getBody(),
                b.getAudienceType(),
                b.getTargetGrade(),
                b.getTargetTeacherId(),
                b.isShowAsBanner(),
                b.getBannerSeverity(),
                b.getStatus(),
                b.getScheduledAt(),
                b.getExpiresAt(),
                b.getEstimatedRecipients(),
                b.getDeliveredCount(),
                b.getFailedCount(),
                b.getRetryCount(),
                b.getLastError(),
                b.getReason(),
                b.getCreatedBy(),
                b.getCreatedAt(),
                b.getCompletedAt(),
                b.getCancelledBy(),
                b.getCancelledAt(),
                idempotentReplay
        );
    }
}
