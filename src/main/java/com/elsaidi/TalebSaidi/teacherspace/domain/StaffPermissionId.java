package com.elsaidi.TalebSaidi.teacherspace.domain;

import com.elsaidi.TalebSaidi.common.security.StaffPermission;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import lombok.AccessLevel;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

/**
 * Composite primary key for {@code staff_permissions (staff_id, permission)} in V001__identity.sql (TEN-003).
 */
@Getter
@EqualsAndHashCode
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Embeddable
public class StaffPermissionId implements Serializable {

    @Column(name = "staff_id", nullable = false, updatable = false)
    private UUID staffId;

    @Enumerated(EnumType.STRING)
    @Column(name = "permission", nullable = false, updatable = false, length = 50)
    private StaffPermission permission;

    public StaffPermissionId(UUID staffId, StaffPermission permission) {
        this.staffId = Objects.requireNonNull(staffId, "staffId must not be null");
        this.permission = Objects.requireNonNull(permission, "permission must not be null");
    }
}
