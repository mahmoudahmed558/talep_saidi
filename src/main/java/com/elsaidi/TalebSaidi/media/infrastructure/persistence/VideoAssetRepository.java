package com.elsaidi.TalebSaidi.media.infrastructure.persistence;

import com.elsaidi.TalebSaidi.media.application.VideoProcessingStatus;
import com.elsaidi.TalebSaidi.media.domain.VideoAsset;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Spring Data JPA repository for {@link VideoAsset} entities (MED-003, MED-004).
 */
@Repository
public interface VideoAssetRepository extends JpaRepository<VideoAsset, UUID> {

    Optional<VideoAsset> findByIdAndTeacherId(UUID id, UUID teacherId);

    Optional<VideoAsset> findByProviderVideoId(String providerVideoId);

    Optional<VideoAsset> findByProviderAndProviderVideoId(String provider, String providerVideoId);

    Page<VideoAsset> findByTeacherIdOrderByCreatedAtDesc(UUID teacherId, Pageable pageable);

    List<VideoAsset> findByStatusInAndCreatedAtBefore(Collection<VideoProcessingStatus> statuses, Instant cutoff);
}
