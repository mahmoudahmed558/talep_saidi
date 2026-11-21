package com.elsaidi.TalebSaidi.media.application;

import com.elsaidi.TalebSaidi.media.infrastructure.persistence.VideoAssetRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Public application-layer gateway inside {@code media.application} allowing other modules (e.g., {@code catalog})
 * to validate video asset ownership and processing readiness without crossing into {@code media.infrastructure}
 * or referencing JPA entities across module boundaries (CAT-003, ArchUnit rule).
 */
@Service
@RequiredArgsConstructor
public class VideoAssetCatalogGateway {

    private final VideoAssetRepository videoAssetRepository;

    @Transactional(readOnly = true)
    public Optional<VideoAssetSummary> findAssetForTeacher(UUID assetId, UUID teacherId) {
        Objects.requireNonNull(assetId, "assetId must not be null");
        Objects.requireNonNull(teacherId, "teacherId must not be null");

        return videoAssetRepository.findByIdAndTeacherId(assetId, teacherId)
                .map(asset -> new VideoAssetSummary(
                        asset.getId(),
                        asset.getTeacherId(),
                        asset.getStatus(),
                        asset.getDurationSec(),
                        asset.getTitle()
                ));
    }

    @Transactional(readOnly = true)
    public Optional<VideoAssetSummary> findAssetSummary(UUID assetId) {
        if (assetId == null) {
            return Optional.empty();
        }
        return videoAssetRepository.findById(assetId)
                .map(asset -> new VideoAssetSummary(
                        asset.getId(),
                        asset.getTeacherId(),
                        asset.getStatus(),
                        asset.getDurationSec(),
                        asset.getTitle()
                ));
    }
}
