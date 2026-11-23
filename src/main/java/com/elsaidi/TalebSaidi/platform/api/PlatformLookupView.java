package com.elsaidi.TalebSaidi.platform.api;

import com.elsaidi.TalebSaidi.platform.domain.LookupCategory;
import com.elsaidi.TalebSaidi.platform.domain.PlatformLookup;

import java.io.Serializable;

/**
 * Public and Admin projection view for platform lookup entities (ADM-002).
 */
public record PlatformLookupView(
        Long id,
        LookupCategory category,
        String code,
        String nameAr,
        String nameEn,
        int sortOrder,
        boolean active,
        String metadata
) implements Serializable {

    public static PlatformLookupView from(PlatformLookup entity) {
        return new PlatformLookupView(
                entity.getId(),
                entity.getCategory(),
                entity.getCode(),
                entity.getNameAr(),
                entity.getNameEn(),
                entity.getSortOrder(),
                entity.isActive(),
                entity.getMetadata()
        );
    }
}
