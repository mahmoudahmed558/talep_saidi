package com.elsaidi.TalebSaidi.enrollment.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Single-use activation code record storing ONLY the keyed HMAC-SHA256 digest ({@code CHAR(64)}),
 * never plaintext (V003__enrollment_learning.sql, ENR-002, BR-05).
 */
@Entity
@Table(name = "activation_codes")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ActivationCode {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false, updatable = false)
    private Long id;

    @Column(name = "batch_id", nullable = false, updatable = false)
    private UUID batchId;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "code_hash", nullable = false, updatable = false, length = 64, columnDefinition = "char(64)")
    private String codeHash;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 10)
    private ActivationCodeStatus status = ActivationCodeStatus.NEW;

    @Column(name = "used_by")
    private UUID usedBy;

    @Column(name = "used_at")
    private Instant usedAt;

    private ActivationCode(UUID batchId, String codeHash) {
        this.batchId = Objects.requireNonNull(batchId, "batchId must not be null");
        if (codeHash == null || codeHash.length() != 64) {
            throw new IllegalArgumentException("codeHash must be a 64-character lowercase hex HMAC-SHA256 digest");
        }
        this.codeHash = codeHash;
        this.status = ActivationCodeStatus.NEW;
    }

    public static ActivationCode createNew(UUID batchId, String codeHash) {
        return new ActivationCode(batchId, codeHash);
    }

    @Override
    public String toString() {
        return "ActivationCode{id=" + id + ", batchId=" + batchId + ", status=" + status + '}';
    }
}
