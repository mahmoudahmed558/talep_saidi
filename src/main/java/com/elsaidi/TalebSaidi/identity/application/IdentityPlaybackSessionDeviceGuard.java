package com.elsaidi.TalebSaidi.identity.application;

import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.common.security.PlatformRoles;
import com.elsaidi.TalebSaidi.common.security.PlaybackSessionDeviceGuard;
import com.elsaidi.TalebSaidi.identity.domain.Device;
import com.elsaidi.TalebSaidi.identity.domain.DeviceFingerprintHasher;
import com.elsaidi.TalebSaidi.identity.infrastructure.DeviceRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Identity-module implementation of {@link PlaybackSessionDeviceGuard} (MED-005, ID-010, D-013, D-021).
 *
 * <p>Enforces two server-side invariants on every authenticated playback token request:
 * <ol>
 *   <li><strong>Live Single Session (BR-04 / D-013):</strong> The JWT's {@code sessionId} must still match
 *       the user's live {@code active_session_id} and account must remain {@code ACTIVE}.</li>
 *   <li><strong>Device Binding (D-021):</strong> For students (or all roles if configured) who have bound a
 *       registered device, playback requires a matching {@code ACTIVE} device fingerprint; revoked devices or
 *       mismatched fingerprints from a second device are rejected fail-closed.</li>
 * </ol>
 * </p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class IdentityPlaybackSessionDeviceGuard implements PlaybackSessionDeviceGuard {

    private final ActiveSessionStore activeSessionStore;
    private final DeviceRepository deviceRepository;
    private final AppProperties appProperties;

    @Override
    @Transactional(readOnly = true)
    public void verifyActiveSession(AuthenticatedUser caller) {
        Objects.requireNonNull(caller, "caller must not be null");
        if (caller.userId() == null || caller.sessionId() == null
                || !activeSessionStore.isSessionActive(caller.userId(), caller.sessionId())) {
            log.warn("SESSION_DENIED reason=SESSION_INACTIVE userId={}", caller.userId());
            throw new BusinessException(
                    ErrorCode.SESSION_EXPIRED,
                    "Session has expired or was terminated from another device");
        }
    }

    @Override
    @Transactional(readOnly = true)
    public void verifyActiveSessionAndDevice(AuthenticatedUser caller, String rawDeviceFingerprint) {
        verifyActiveSession(caller);

        AppProperties.DeviceProperties deviceProps = appProperties.getSecurity().getDevice();
        boolean deviceCheckApplies = !deviceProps.isEnforceDeviceLimitForStudentsOnly()
                || PlatformRoles.STUDENT.equalsIgnoreCase(caller.role());

        if (!deviceCheckApplies) {
            return;
        }

        List<Device> userDevices = deviceRepository.findAllByUserIdOrderByLastSeenAtDesc(caller.userId());
        if (userDevices.isEmpty()) {
            // Backward-compatible: account has not yet bound a device fingerprint at login
            return;
        }

        long activeDevices = userDevices.stream().filter(Device::isActive).count();
        if (activeDevices == 0) {
            log.warn("PLAYBACK_DENIED reason=ALL_DEVICES_REVOKED userId={}", caller.userId());
            throw new BusinessException(ErrorCode.DEVICE_REVOKED);
        }

        if (rawDeviceFingerprint == null || rawDeviceFingerprint.isBlank()) {
            log.warn("PLAYBACK_DENIED reason=MISSING_DEVICE_FINGERPRINT userId={}", caller.userId());
            throw new BusinessException(
                    ErrorCode.DEVICE_LIMIT_REACHED,
                    "Registered device fingerprint header (X-Device-Fingerprint) is required for playback");
        }

        String fpHash = DeviceFingerprintHasher.hash(
                caller.userId(),
                rawDeviceFingerprint,
                deviceProps.getFingerprintPepper());

        Optional<Device> matched = deviceRepository.findByUserIdAndFingerprintHash(caller.userId(), fpHash);
        if (matched.isEmpty()) {
            log.warn("PLAYBACK_DENIED reason=UNREGISTERED_DEVICE userId={}", caller.userId());
            throw new BusinessException(
                    ErrorCode.DEVICE_LIMIT_REACHED,
                    "Playback is restricted to your registered device");
        }

        if (!matched.get().isActive()) {
            log.warn("PLAYBACK_DENIED reason=DEVICE_REVOKED userId={} deviceId={}",
                    caller.userId(), matched.get().getId());
            throw new BusinessException(ErrorCode.DEVICE_REVOKED);
        }
    }
}
