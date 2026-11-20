package com.elsaidi.TalebSaidi.teacherspace.domain;

import com.elsaidi.TalebSaidi.common.security.StaffPermission;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.Objects;
import java.util.UUID;

/**
 * Granular permission row granted to a teaching assistant in {@code staff_permissions} (TEN-003).
 * Hard-deleted immediately upon revoke or cascade-deleted if the parent {@code teacher_staff} row is removed.
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "staff_permissions")
public class StaffPermissionGrant {

    @EmbeddedId
    private StaffPermissionId id;

    private StaffPermissionGrant(StaffPermissionId id) {
        this.id = Objects.requireNonNull(id, "id must not be null");
    }

    public static StaffPermissionGrant of(UUID staffId, StaffPermission permission) {
        return new StaffPermissionGrant(new StaffPermissionId(staffId, permission));
    }

    public UUID getStaffId() {
        return id.getStaffId();
    }

    public StaffPermission getPermission() {
        return id.getPermission();
    }
}
