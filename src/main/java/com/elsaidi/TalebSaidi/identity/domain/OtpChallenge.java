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
 * OTP challenge entity mapped to {@code otp_challenges} in {@code V001__identity.sql} (ID-003).
 * <p>
 * Stores only the 64-character HMAC-SHA256 {@code codeHash} (never the plaintext OTP),
 * tracks failed verification {@code attempts}, enforces short-lived {@code expiresAt},
 * and guarantees single-use consumption via {@code consumedAt}.
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "otp_challenges")
public class OtpChallenge {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @Column(name = "phone", nullable = false, length = 20, updatable = false)
    private String phone;

    @Enumerated(EnumType.STRING)
    @Column(name = "purpose", nullable = false, length = 20, updatable = false)
    private OtpPurpose purpose;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "code_hash", nullable = false, length = 64, updatable = false, columnDefinition = "char(64)")
    private String codeHash;

    @Column(name = "attempts", nullable = false)
    private int attempts = 0;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "consumed_at")
    private Instant consumedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    private OtpChallenge(
            String normalizedPhone,
            OtpPurpose purpose,
            String codeHash,
            Instant createdAt,
            Instant expiresAt) {
        this.phone = PhoneNormalizer.normalize(normalizedPhone);
        this.purpose = Objects.requireNonNull(purpose, "purpose must not be null");
        if (codeHash == null || codeHash.length() != 64) {
            throw new IllegalArgumentException("codeHash must be a 64-character hex SHA-256 digest");
        }
        this.codeHash = codeHash;
        this.attempts = 0;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
        this.expiresAt = Objects.requireNonNull(expiresAt, "expiresAt must not be null");
        if (!expiresAt.isAfter(createdAt)) {
            throw new IllegalArgumentException("expiresAt must be strictly after createdAt");
        }
    }

    public static OtpChallenge create(
            String rawOrNormalizedPhone,
            OtpPurpose purpose,
            String codeHash,
            Instant createdAt,
            Instant expiresAt) {
        return new OtpChallenge(rawOrNormalizedPhone, purpose, codeHash, createdAt, expiresAt);
    }

    /**
     * Returns true if this challenge has already been used.
     */
    public boolean isConsumed() {
        return this.consumedAt != null;
    }

    /**
     * Returns true if {@code now} is at or after {@code expiresAt}.
     */
    public boolean isExpired(Instant now) {
        Objects.requireNonNull(now, "now must not be null");
        return !now.isBefore(this.expiresAt);
    }

    /**
     * Returns true if failed attempts have reached or exceeded {@code maxAttempts}.
     */
    public boolean isExhausted(int maxAttempts) {
        return this.attempts >= maxAttempts;
    }

    /**
     * Increments the failed verification attempts counter.
     */
    public int incrementAttempts() {
        this.attempts += 1;
        return this.attempts;
    }

    /**
     * Marks this challenge as consumed at the given timestamp.
     */
    public void markConsumed(Instant now) {
        Objects.requireNonNull(now, "now must not be null");
        if (isConsumed()) {
            throw new IllegalStateException("OTP challenge is already consumed");
        }
        this.consumedAt = now;
    }

    /**
     * Immediately expires an unconsumed challenge (e.g., when superseded by a resent OTP).
     */
    public void expireAt(Instant now) {
        Objects.requireNonNull(now, "now must not be null");
        if (this.expiresAt.isAfter(now)) {
            this.expiresAt = now;
        }
    }

    @Override
    public String toString() {
        return "OtpChallenge{" +
                "id=" + id +
                ", phone='" + PhoneNormalizer.maskSafe(phone) + '\'' +
                ", purpose=" + purpose +
                ", attempts=" + attempts +
                ", expiresAt=" + expiresAt +
                ", consumed=" + isConsumed() +
                '}';
    }
}
