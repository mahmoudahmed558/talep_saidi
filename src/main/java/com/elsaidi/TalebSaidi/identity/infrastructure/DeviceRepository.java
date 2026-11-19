package com.elsaidi.TalebSaidi.identity.infrastructure;

import com.elsaidi.TalebSaidi.identity.domain.Device;
import com.elsaidi.TalebSaidi.identity.domain.DeviceStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DeviceRepository extends JpaRepository<Device, UUID> {

    Optional<Device> findByUserIdAndFingerprintHash(UUID userId, String fingerprintHash);

    List<Device> findAllByUserIdOrderByLastSeenAtDesc(UUID userId);

    long countByUserIdAndStatus(UUID userId, DeviceStatus status);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE Device d SET d.status = com.elsaidi.TalebSaidi.identity.domain.DeviceStatus.REVOKED "
            + "WHERE d.userId = :userId AND d.status = com.elsaidi.TalebSaidi.identity.domain.DeviceStatus.ACTIVE")
    int revokeAllActiveDevices(@Param("userId") UUID userId);
}
