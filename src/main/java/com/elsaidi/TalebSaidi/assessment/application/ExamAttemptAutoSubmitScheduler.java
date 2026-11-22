package com.elsaidi.TalebSaidi.assessment.application;

import com.elsaidi.TalebSaidi.common.concurrency.ShedLockLeaseManager;
import com.elsaidi.TalebSaidi.common.config.AppProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * Clustered background scheduler that automatically finalizes expired ({@code TIMEOUT}) and
 * disconnected ({@code DISCONNECT_TIMEOUT}, D-014) exam attempts (ASM-012, DB-010 Pattern 3 & 5).
 *
 * <p>Uses a two-layer concurrency guarantee:
 * <ol>
 *   <li>Distributed lease via {@link ShedLockLeaseManager} on PostgreSQL {@code shedlock} table.</li>
 *   <li>Disjoint row-level batching via {@code FOR UPDATE OF a SKIP LOCKED} inside
 *       {@link ExamAttemptSubmissionService#processExpiredAttemptsBatch(Instant, int)}.</li>
 * </ol>
 * </p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ExamAttemptAutoSubmitScheduler {

    public static final String SHEDLOCK_NAME = "exam_attempt_auto_submit";

    private final ShedLockLeaseManager shedLockLeaseManager;
    private final ExamAttemptSubmissionService submissionService;
    private final AppProperties appProperties;

    @Scheduled(fixedDelayString = "${app.assessment.auto-submit-interval-ms:15000}")
    public void scheduledAutoSubmitTick() {
        if (!appProperties.getAssessment().isAutoSubmitEnabled()) {
            return;
        }
        try {
            runScheduledAutoSubmit(submissionService.getClock().instant(), shedLockLeaseManager.getDefaultNodeId());
        } catch (Exception ex) {
            log.error("ASSESSMENT_EVENT=AUTO_SUBMIT_SCHEDULER_ERROR message={}", ex.getMessage(), ex);
        }
    }

    /**
     * Executes a ShedLock-protected auto-submit sweep at {@code nowUtc} as {@code nodeId}.
     *
     * @return count of finalized attempts, or {@code -1} if another cluster node currently holds the lease
     */
    public int runScheduledAutoSubmit(Instant nowUtc, String nodeId) {
        Objects.requireNonNull(nowUtc, "nowUtc must not be null");
        Duration lockDuration = Duration.ofSeconds(Math.max(5, appProperties.getAssessment().getAutoSubmitLockSeconds()));
        int batchSize = Math.max(1, appProperties.getAssessment().getAutoSubmitBatchSize());

        boolean acquired = shedLockLeaseManager.tryAcquire(SHEDLOCK_NAME, lockDuration, nowUtc, nodeId);
        if (!acquired) {
            log.debug("ASSESSMENT_EVENT=AUTO_SUBMIT_LOCK_SKIPPED lockName={} nodeId={}", SHEDLOCK_NAME, nodeId);
            return -1;
        }

        try {
            int totalProcessed = 0;
            while (true) {
                int batchProcessed = submissionService.processExpiredAttemptsBatch(nowUtc, batchSize);
                totalProcessed += batchProcessed;
                if (batchProcessed < batchSize) {
                    break;
                }
            }
            return totalProcessed;
        } finally {
            shedLockLeaseManager.release(SHEDLOCK_NAME, nowUtc, Duration.ZERO, nodeId);
        }
    }
}
