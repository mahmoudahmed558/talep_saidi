package com.elsaidi.TalebSaidi.identity.application;

import com.elsaidi.TalebSaidi.common.audit.AuditTrailPublisher;
import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.identity.api.DeviceResetResponse;
import com.elsaidi.TalebSaidi.identity.api.DeviceView;
import com.elsaidi.TalebSaidi.identity.domain.Device;
import com.elsaidi.TalebSaidi.identity.domain.DeviceFingerprintHasher;
import com.elsaidi.TalebSaidi.identity.domain.DeviceStatus;
import com.elsaidi.TalebSaidi.identity.domain.PhoneNormalizer;
import com.elsaidi.TalebSaidi.identity.domain.User;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.identity.infrastructure.DeviceRepository;
import com.elsaidi.TalebSaidi.identity.infrastructure.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Manages registered devices per user and enforces the Product Owner's 1-device-per-student rule (ID-010, D-021).
 * <p>
 * Concurrency guarantee: acquires a row-level {@code PESSIMISTIC_WRITE} lock on the {@code users} record
 * before checking active device count and registering a new device, preventing concurrent multi-device logins
 * from bypassing {@code maxStudentDevices} (default: {@code 1}).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DeviceManagementService {

    private final DeviceRepository deviceRepository;
    private final UserRepository userRepository;
    private final ActiveSessionStore activeSessionStore;
    private final AppProperties appProperties;
    private final AuditTrailPublisher auditTrailPublisher;

    /**
     * Verifies or registers the caller's device during login.
     *
     * @return the registered active {@code deviceId}, or {@code null} when no fingerprint was supplied and the user
     *         has not yet bound any device.
     */
    @Transactional(noRollbackFor = BusinessException.class)
    public UUID registerOrVerifyOnLogin(User user, String rawDeviceFingerprint, String deviceLabel, Instant now) {
        Objects.requireNonNull(user, "user must not be null");
        Objects.requireNonNull(now, "now must not be null");

        AppProperties.DeviceProperties props = appProperties.getSecurity().getDevice();
        boolean limitApplies = !props.isEnforceDeviceLimitForStudentsOnly() || user.getRole() == UserRole.STUDENT;
        int maxDevices = Math.max(1, props.getMaxStudentDevices());

        // Lock the user row to serialize concurrent logins from distinct devices for the same account
        userRepository.findByIdForUpdate(user.getId());

        if (rawDeviceFingerprint == null || rawDeviceFingerprint.isBlank()) {
            if (limitApplies && deviceRepository.countByUserIdAndStatus(user.getId(), DeviceStatus.ACTIVE) >= maxDevices) {
                log.warn("AUTH_EVENT=DEVICE_FINGERPRINT_REQUIRED userId={} phone={} maxDevices={}",
                        user.getId(), PhoneNormalizer.maskSafe(user.getPhone()), maxDevices);
                throw new BusinessException(ErrorCode.DEVICE_LIMIT_REACHED);
            }
            return null;
        }

        String fpHash = DeviceFingerprintHasher.hash(user.getId(), rawDeviceFingerprint, props.getFingerprintPepper());
        Optional<Device> existingOpt = deviceRepository.findByUserIdAndFingerprintHash(user.getId(), fpHash);

        if (existingOpt.isPresent()) {
            Device existing = existingOpt.get();
            if (existing.isActive()) {
                existing.touch(now, deviceLabel);
                deviceRepository.saveAndFlush(existing);
                return existing.getId();
            }
            // Device was previously revoked: can only be reactivated if active count is below limit
            long activeCount = deviceRepository.countByUserIdAndStatus(user.getId(), DeviceStatus.ACTIVE);
            if (limitApplies && activeCount >= maxDevices) {
                log.warn("AUTH_EVENT=DEVICE_LIMIT_BLOCKED reason=REVOKED_DEVICE_AT_CAP userId={} phone={} activeCount={} maxDevices={}",
                        user.getId(), PhoneNormalizer.maskSafe(user.getPhone()), activeCount, maxDevices);
                throw new BusinessException(ErrorCode.DEVICE_LIMIT_REACHED);
            }
            existing.reactivate(now, deviceLabel);
            deviceRepository.saveAndFlush(existing);
            log.info("AUTH_EVENT=DEVICE_REACTIVATED userId={} deviceId={} phone={}",
                    user.getId(), existing.getId(), PhoneNormalizer.maskSafe(user.getPhone()));
            return existing.getId();
        }

        // Brand-new device fingerprint
        long activeCount = deviceRepository.countByUserIdAndStatus(user.getId(), DeviceStatus.ACTIVE);
        if (limitApplies && activeCount >= maxDevices) {
            log.warn("AUTH_EVENT=DEVICE_LIMIT_BLOCKED reason=NEW_DEVICE_EXCEEDS_MAX userId={} phone={} activeCount={} maxDevices={}",
                    user.getId(), PhoneNormalizer.maskSafe(user.getPhone()), activeCount, maxDevices);
            throw new BusinessException(ErrorCode.DEVICE_LIMIT_REACHED);
        }

        Device created = Device.register(user.getId(), fpHash, deviceLabel, now);
        Device saved = deviceRepository.saveAndFlush(created);
        log.info("AUTH_EVENT=DEVICE_REGISTERED userId={} deviceId={} phone={} label={}",
                user.getId(), saved.getId(), PhoneNormalizer.maskSafe(user.getPhone()), saved.getLabel());

        auditTrailPublisher.publishAs(
                user.getId(),
                user.getRole().name(),
                "DEVICE_REGISTERED",
                "DEVICE",
                saved.getId().toString(),
                java.util.Map.of(
                        "label", saved.getLabel() != null ? saved.getLabel() : "",
                        "phone", PhoneNormalizer.maskSafe(user.getPhone())
                )
        );
        return saved.getId();
    }

    @Transactional(readOnly = true)
    public boolean isDeviceActive(UUID deviceId) {
        if (deviceId == null) {
            return true;
        }
        return deviceRepository.findById(deviceId).map(Device::isActive).orElse(false);
    }

    @Transactional(readOnly = true)
    public List<DeviceView> listUserDevices(UUID userId) {
        return deviceRepository.findAllByUserIdOrderByLastSeenAtDesc(userId).stream()
                .map(d -> new DeviceView(d.getId(), d.getLabel(), d.getStatus(), d.getFirstSeenAt(), d.getLastSeenAt()))
                .toList();
    }

    @Transactional(readOnly = true)
    public long countActiveDevices(UUID userId) {
        return deviceRepository.countByUserIdAndStatus(userId, DeviceStatus.ACTIVE);
    }

    /**
     * Revokes all active devices, terminates the active session (DB + Redis), and revokes all active
     * refresh tokens for {@code targetUserId} so the student can bind a new device on next login.
     */
    @Transactional
    public DeviceResetResponse resetDevices(UUID targetUserId, UUID actorUserId) {
        Objects.requireNonNull(targetUserId, "targetUserId must not be null");
        User target = userRepository.findByIdForUpdate(targetUserId)
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));

        Instant now = Instant.now();
        int revokedDevices = deviceRepository.revokeAllActiveDevices(targetUserId);
        target.clearActiveSession();
        userRepository.saveAndFlush(target);
        int revokedRefreshTokens = userRepository.revokeActiveRefreshTokens(targetUserId, now);
        activeSessionStore.evictSession(targetUserId);

        log.info("AUTH_EVENT=DEVICES_RESET targetUserId={} actorUserId={} phone={} revokedDevices={} revokedRefreshTokens={}",
                targetUserId, actorUserId, PhoneNormalizer.maskSafe(target.getPhone()), revokedDevices, revokedRefreshTokens);

        auditTrailPublisher.publishAs(
                actorUserId,
                null,
                "DEVICES_RESET",
                "USER",
                targetUserId.toString(),
                java.util.Map.of(
                        "phone", PhoneNormalizer.maskSafe(target.getPhone()),
                        "revokedDevicesCount", revokedDevices,
                        "revokedRefreshTokensCount", revokedRefreshTokens
                )
        );

        return new DeviceResetResponse(targetUserId, revokedDevices, revokedRefreshTokens, now);
    }
}
