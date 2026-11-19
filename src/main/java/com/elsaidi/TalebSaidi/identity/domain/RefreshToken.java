package com.elsaidi.TalebSaidi.identity.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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
 * Refresh token record mapped to {@code refresh_tokens} (V001). Only the SHA-256 hex digest of the opaque token
 * is stored. A token is single-use ({@code usedAt}) and belongs to a rotation {@code familyId}; replay of a used
 * token revokes the whole family (ID-009).
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "refresh_tokens")
public class RefreshToken {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "family_id", nullable = false, updatable = false)
    private UUID familyId;

    @Column(name = "device_id", updatable = false)
    private UUID deviceId;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "token_hash", nullable = false, length = 64, updatable = false, columnDefinition = "char(64)")
    private String tokenHash;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    @Column(name = "used_at", insertable = false, updatable = false)
    private Instant usedAt;

    @Column(name = "revoked_at", insertable = false, updatable = false)
    private Instant revokedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public static RefreshToken create(UUID userId, UUID familyId, UUID deviceId, String tokenHash,
                                      Instant createdAt, Instant expiresAt) {
        RefreshToken t = new RefreshToken();
        t.userId = Objects.requireNonNull(userId);
        t.familyId = Objects.requireNonNull(familyId);
        t.deviceId = deviceId;
        if (tokenHash == null || tokenHash.length() != 64) {
            throw new IllegalArgumentException("tokenHash must be a 64-char SHA-256 hex digest");
        }
        t.tokenHash = tokenHash;
        t.createdAt = Objects.requireNonNull(createdAt);
        t.expiresAt = Objects.requireNonNull(expiresAt);
        return t;
    }

    @Override
    public String toString() {
        return "RefreshToken{id=" + id + ", userId=" + userId + ", familyId=" + familyId
                + ", expiresAt=" + expiresAt + ", used=" + (usedAt != null) + ", revoked=" + (revokedAt != null) + '}';
    }
}
