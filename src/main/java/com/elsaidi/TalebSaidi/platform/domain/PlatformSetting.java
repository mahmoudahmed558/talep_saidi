package com.elsaidi.TalebSaidi.platform.domain;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Domain entity representing a centralized platform setting or retention policy (ADM-002).
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "platform_settings")
public class PlatformSetting {

    @Id
    @Column(name = "key", nullable = false, length = 64)
    private String key;

    @Column(name = "value", nullable = false, columnDefinition = "TEXT")
    private String value;

    @Enumerated(EnumType.STRING)
    @Column(name = "value_type", nullable = false, length = 20)
    private SettingValueType valueType;

    @Enumerated(EnumType.STRING)
    @Column(name = "category", nullable = false, length = 30)
    private SettingCategory category;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Column(name = "is_public", nullable = false)
    private boolean isPublic;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "updated_by")
    private UUID updatedBy;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public static PlatformSetting create(
            String key,
            String value,
            SettingValueType valueType,
            SettingCategory category,
            String description,
            boolean isPublic) {
        validateKey(key);
        Objects.requireNonNull(valueType, "valueType must not be null");
        Objects.requireNonNull(category, "category must not be null");
        validateValueFormat(value, valueType);

        PlatformSetting setting = new PlatformSetting();
        setting.key = key.trim();
        setting.value = value != null ? value.trim() : "";
        setting.valueType = valueType;
        setting.category = category;
        setting.description = description != null ? description.trim() : null;
        setting.isPublic = isPublic;
        setting.version = 0L;
        setting.updatedAt = Instant.now();
        return setting;
    }

    public void updateValue(String newValue, UUID actorId) {
        validateValueFormat(newValue, this.valueType);
        this.value = newValue != null ? newValue.trim() : "";
        this.updatedBy = actorId;
        this.updatedAt = Instant.now();
    }

    public static void validateValueFormat(String val, SettingValueType type) {
        if (type == SettingValueType.INTEGER) {
            if (val == null || val.isBlank()) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Integer setting value must not be blank");
            }
            try {
                int parsed = Integer.parseInt(val.trim());
                if (parsed < 0) {
                    throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Integer setting value cannot be negative: " + parsed);
                }
            } catch (NumberFormatException e) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Setting value is not a valid integer: " + val);
            }
        } else if (type == SettingValueType.BOOLEAN) {
            if (val == null || (!val.trim().equalsIgnoreCase("true") && !val.trim().equalsIgnoreCase("false"))) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Boolean setting value must be either 'true' or 'false'");
            }
        } else if (type == SettingValueType.JSON) {
            if (val == null || val.isBlank() || (!val.trim().startsWith("{") && !val.trim().startsWith("["))) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "JSON setting value must be a valid JSON object or array");
            }
        }
    }

    private static void validateKey(String k) {
        if (k == null || k.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Setting key must not be blank");
        }
        if (k.length() > 64) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Setting key cannot exceed 64 characters");
        }
    }
}
