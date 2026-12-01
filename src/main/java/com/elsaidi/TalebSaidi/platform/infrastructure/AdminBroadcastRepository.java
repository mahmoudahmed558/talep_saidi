package com.elsaidi.TalebSaidi.platform.infrastructure;

import com.elsaidi.TalebSaidi.platform.domain.AdminBroadcast;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AdminBroadcastRepository extends JpaRepository<AdminBroadcast, UUID> {

    Optional<AdminBroadcast> findByIdempotencyKey(String idempotencyKey);

    Page<AdminBroadcast> findAllByOrderByCreatedAtDesc(Pageable pageable);

    @Query("""
            SELECT b FROM AdminBroadcast b
            WHERE b.status = :scheduledStatus
              AND b.scheduledAt IS NOT NULL
              AND b.scheduledAt <= :now
            ORDER BY b.scheduledAt ASC
            """)
    List<AdminBroadcast> findDueScheduled(
            @Param("scheduledStatus") AdminBroadcast.BroadcastStatus scheduledStatus,
            @Param("now") Instant now);

    @Query("""
            SELECT b FROM AdminBroadcast b
            WHERE b.status NOT IN ('CANCELLED', 'EXPIRED')
              AND b.expiresAt IS NOT NULL
              AND b.expiresAt <= :now
            """)
    List<AdminBroadcast> findExpired(@Param("now") Instant now);

    @Query("""
            SELECT b FROM AdminBroadcast b
            WHERE b.showAsBanner = true
              AND b.status IN ('QUEUED', 'PROCESSING', 'COMPLETED', 'PARTIAL_FAILURE')
              AND (b.scheduledAt IS NULL OR b.scheduledAt <= :now)
              AND (b.expiresAt IS NULL OR b.expiresAt > :now)
            ORDER BY
              CASE b.bannerSeverity
                WHEN 'CRITICAL' THEN 0
                WHEN 'WARNING' THEN 1
                ELSE 2
              END,
              b.createdAt DESC
            """)
    List<AdminBroadcast> findActiveBanners(@Param("now") Instant now);
}
