package com.elsaidi.TalebSaidi.catalog.api;

import java.util.UUID;

public record PublicSectionView(
        UUID id,
        String title,
        int sortOrder
) {
}
