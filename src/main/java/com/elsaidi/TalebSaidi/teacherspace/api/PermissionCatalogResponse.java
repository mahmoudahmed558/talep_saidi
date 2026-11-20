package com.elsaidi.TalebSaidi.teacherspace.api;

import com.elsaidi.TalebSaidi.common.security.PermissionBundle;
import com.elsaidi.TalebSaidi.common.security.StaffPermission;

import java.util.List;
import java.util.Set;

/**
 * Discovery projection exposing the 7 canonical assistant permissions and 4 optional bundles (TEN-003).
 */
public record PermissionCatalogResponse(
        List<PermissionDescriptor> permissions,
        List<BundleDescriptor> bundles
) {
    public record PermissionDescriptor(
            StaffPermission key,
            String arabicTitle,
            String description,
            String category
    ) {
        public static PermissionDescriptor from(StaffPermission permission) {
            return new PermissionDescriptor(
                    permission,
                    permission.getArabicTitle(),
                    permission.getDescription(),
                    permission.getCategory()
            );
        }
    }

    public record BundleDescriptor(
            PermissionBundle key,
            String arabicTitle,
            String description,
            Set<StaffPermission> permissions
    ) {
        public static BundleDescriptor from(PermissionBundle bundle) {
            return new BundleDescriptor(
                    bundle,
                    bundle.getArabicTitle(),
                    bundle.getDescription(),
                    bundle.getPermissions()
            );
        }
    }
}
