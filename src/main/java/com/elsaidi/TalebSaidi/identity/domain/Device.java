package com.elsaidi.TalebSaidi.identity.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UuidGenerator;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Registered user device mapped to {@code devices} in {@code V001__identity.sql} (ID-010, D-021).
 * Stores only a 64-character salted HMAC-SHA256 {@code fingerprintHash} (no PII).
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "devices")
public class Device {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "fingerprint_hash", nullable = false, length = 64, updatable = false, columnDefinition = "char(64)")
    private String fingerprintHash;

    @Column(name = "label", length = 100)
    private String label;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private DeviceStatus status = DeviceStatus.ACTIVE;

    @Column(name = "first_seen_at", nullable = false, updatable = false)
    private Instant firstSeenAt;

    @Column(name = "last_seen_at", nullable = false)
    private Instant lastSeenAt;

    public static Device register(UUID userId, String fingerprintHash, String label, Instant now) {
        Device device = new Device();
        device.userId = Objects.requireNonNull(userId, "userId must not be null");
        if (fingerprintHash == null || fingerprintHash.length() != 64) {
            throw new IllegalArgumentException("fingerprintHash must be a 64-character hex digest");
        }
        device.fingerprintHash = fingerprintHash;
        device.label = sanitizeLabel(label);
        device.status = DeviceStatus.ACTIVE;
        device.firstSeenAt = Objects.requireNonNull(now, "now must not be null");
        device.lastSeenAt = now;
        return device;
    }

    public boolean isActive() {
        return this.status == DeviceStatus.ACTIVE;
    }

    public void touch(Instant now, String newLabel) {
        this.lastSeenAt = Objects.requireNonNull(now, "now must not be null");
        String cleaned = sanitizeLabel(newLabel);
        if (cleaned != null) {
            this.label = cleaned;
        }
    }

    public void revoke() {
        this.status = DeviceStatus.REVOKED;
    }

    public void reactivate(Instant now, String newLabel) {
        this.status = DeviceStatus.ACTIVE;
        touch(now, newLabel);
    }

    private static String sanitizeLabel(String rawLabel) {
        if (rawLabel == null || rawLabel.isBlank()) {
            return null;
        }
        String trimmed = rawLabel.trim();
        return trimmed.length() > 100 ? trimmed.substring(0, 100) : trimmed;
    }

    @Override
    public String toString() {
        return "Device{id=" + id + ", userId=" + userId + ", label='" + label + "', status=" + status + '}';
    }
}
