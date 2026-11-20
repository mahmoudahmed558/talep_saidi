package com.elsaidi.TalebSaidi.teacherspace.infrastructure;

import com.elsaidi.TalebSaidi.common.security.StaffPermission;
import com.elsaidi.TalebSaidi.teacherspace.domain.StaffPermissionGrant;
import com.elsaidi.TalebSaidi.teacherspace.domain.StaffPermissionId;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

@Repository
public interface StaffPermissionRepository extends JpaRepository<StaffPermissionGrant, StaffPermissionId> {

    List<StaffPermissionGrant> findAllByIdStaffId(UUID staffId);

    List<StaffPermissionGrant> findAllByIdStaffIdIn(Collection<UUID> staffIds);

    boolean existsByIdStaffIdAndIdPermission(UUID staffId, StaffPermission permission);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM StaffPermissionGrant g WHERE g.id.staffId = :staffId AND g.id.permission IN :permissions")
    int deleteByStaffIdAndPermissions(
            @Param("staffId") UUID staffId,
            @Param("permissions") Collection<StaffPermission> permissions);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM StaffPermissionGrant g WHERE g.id.staffId = :staffId")
    int deleteAllByStaffId(@Param("staffId") UUID staffId);
}
