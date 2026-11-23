package com.elsaidi.TalebSaidi.platform.api;

import com.elsaidi.TalebSaidi.platform.domain.PlatformSetting;
import com.elsaidi.TalebSaidi.platform.domain.SettingCategory;
import com.elsaidi.TalebSaidi.platform.domain.SettingValueType;

import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;

/**
 * Admin projection view for platform setting entities (ADM-002).
 */
public record PlatformSettingView(
        String key,
        String value,
        SettingValueType valueType,
        SettingCategory category,
        String description,
        boolean isPublic,
        long version,
        UUID updatedBy,
        Instant updatedAt
) implements Serializable {

    public static PlatformSettingView from(PlatformSetting entity) {
        return new PlatformSettingView(
                entity.getKey(),
                entity.getValue(),
                entity.getValueType(),
                entity.getCategory(),
                entity.getDescription(),
                entity.isPublic(),
                entity.getVersion(),
                entity.getUpdatedBy(),
                entity.getUpdatedAt()
        );
    }
}
