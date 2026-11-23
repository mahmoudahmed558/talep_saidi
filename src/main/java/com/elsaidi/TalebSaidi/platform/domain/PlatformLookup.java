package com.elsaidi.TalebSaidi.platform.domain;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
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

/**
 * Domain entity representing a centralized platform lookup item (grades, subjects, governorates) (ADM-002).
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "platform_lookups")
public class PlatformLookup {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(name = "category", nullable = false, length = 30)
    private LookupCategory category;

    @Column(name = "code", nullable = false, length = 60)
    private String code;

    @Column(name = "name_ar", nullable = false, length = 120)
    private String nameAr;

    @Column(name = "name_en", length = 120)
    private String nameEn;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @Column(name = "is_active", nullable = false)
    private boolean active;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "metadata", columnDefinition = "jsonb")
    private String metadata;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public static PlatformLookup create(
            LookupCategory category,
            String code,
            String nameAr,
            String nameEn,
            int sortOrder,
            boolean active,
            String metadata) {
        Objects.requireNonNull(category, "category must not be null");
        validateCode(code);
        validateNameAr(nameAr);

        PlatformLookup lookup = new PlatformLookup();
        lookup.category = category;
        lookup.code = code.trim().toUpperCase();
        lookup.nameAr = nameAr.trim();
        lookup.nameEn = nameEn != null && !nameEn.isBlank() ? nameEn.trim() : null;
        lookup.sortOrder = sortOrder;
        lookup.active = active;
        lookup.metadata = metadata != null && !metadata.isBlank() ? metadata.trim() : "{}";
        lookup.createdAt = Instant.now();
        lookup.updatedAt = Instant.now();
        return lookup;
    }

    public void update(String nameAr, String nameEn, int sortOrder, boolean active, String metadata) {
        validateNameAr(nameAr);
        this.nameAr = nameAr.trim();
        this.nameEn = nameEn != null && !nameEn.isBlank() ? nameEn.trim() : null;
        this.sortOrder = sortOrder;
        this.active = active;
        if (metadata != null && !metadata.isBlank()) {
            this.metadata = metadata.trim();
        }
        this.updatedAt = Instant.now();
    }

    public void deactivate() {
        this.active = false;
        this.updatedAt = Instant.now();
    }

    public void activate() {
        this.active = true;
        this.updatedAt = Instant.now();
    }

    private static void validateCode(String c) {
        if (c == null || c.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Lookup code must not be blank");
        }
        if (c.length() > 60) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Lookup code cannot exceed 60 characters");
        }
    }

    private static void validateNameAr(String n) {
        if (n == null || n.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Arabic name must not be blank");
        }
        if (n.length() > 120) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Arabic name cannot exceed 120 characters");
        }
    }
}
