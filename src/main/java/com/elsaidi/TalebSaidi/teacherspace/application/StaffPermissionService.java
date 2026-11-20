package com.elsaidi.TalebSaidi.teacherspace.application;

import com.elsaidi.TalebSaidi.common.audit.AuditTrailPublisher;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.security.PermissionBundle;
import com.elsaidi.TalebSaidi.common.security.StaffPermission;
import com.elsaidi.TalebSaidi.common.security.TenantDatabaseSessionHelper;
import com.elsaidi.TalebSaidi.teacherspace.api.PermissionCatalogResponse;
import com.elsaidi.TalebSaidi.teacherspace.api.StaffPermissionsView;
import com.elsaidi.TalebSaidi.teacherspace.domain.StaffPermissionGrant;
import com.elsaidi.TalebSaidi.teacherspace.domain.TeacherProfile;
import com.elsaidi.TalebSaidi.teacherspace.domain.TeacherStaff;
import com.elsaidi.TalebSaidi.teacherspace.infrastructure.StaffPermissionRepository;
import com.elsaidi.TalebSaidi.teacherspace.infrastructure.TeacherProfileRepository;
import com.elsaidi.TalebSaidi.teacherspace.infrastructure.TeacherStaffRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Application service managing the 7 granular assistant permissions and 4 optional bundles (TEN-003).
 *
 * <p>All staff lookups are strictly scoped by {@code (teacherId, staffUserId)} to prevent IDOR across
 * teacher spaces (TEN-004). Permission revocations delete rows immediately so live checks take effect
 * without waiting for JWT expiration.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StaffPermissionService {

    private final TeacherProfileRepository teacherProfileRepository;
    private final TeacherStaffRepository teacherStaffRepository;
    private final StaffPermissionRepository staffPermissionRepository;
    private final TenantDatabaseSessionHelper tenantDbSessionHelper;
    private final AuditTrailPublisher auditTrailPublisher;

    @Transactional(readOnly = true)
    public PermissionCatalogResponse getCatalog() {
        List<PermissionCatalogResponse.PermissionDescriptor> permissions = Arrays.stream(StaffPermission.values())
                .map(PermissionCatalogResponse.PermissionDescriptor::from)
                .toList();
        List<PermissionCatalogResponse.BundleDescriptor> bundles = Arrays.stream(PermissionBundle.values())
                .map(PermissionCatalogResponse.BundleDescriptor::from)
                .toList();
        return new PermissionCatalogResponse(permissions, bundles);
    }

    @Transactional(readOnly = true)
    public StaffPermissionsView getStaffPermissions(UUID teacherId, UUID staffUserId) {
        tenantDbSessionHelper.bindTransactionTenant(teacherId);
        TeacherStaff staff = findScopedStaffOrThrow(teacherId, staffUserId);
        return toView(staff, loadGrantedPermissions(staff.getId()));
    }

    @Transactional
    public StaffPermissionsView grantPermissions(UUID teacherId, UUID staffUserId, Set<StaffPermission> permissions) {
        requireActiveTeacherSpace(teacherId);
        tenantDbSessionHelper.bindTransactionTenant(teacherId);
        TeacherStaff staff = findScopedStaffOrThrow(teacherId, staffUserId);

        Set<StaffPermission> existing = loadGrantedPermissions(staff.getId());
        for (StaffPermission perm : permissions) {
            if (!existing.contains(perm)) {
                staffPermissionRepository.save(StaffPermissionGrant.of(staff.getId(), perm));
            }
        }
        staffPermissionRepository.flush();

        Set<StaffPermission> updated = loadGrantedPermissions(staff.getId());
        auditTrailPublisher.publish(
                "STAFF_PERMISSION_GRANTED",
                "TEACHER_STAFF",
                staff.getId().toString(),
                Map.of(
                        "teacherId", teacherId.toString(),
                        "staffUserId", staffUserId.toString(),
                        "granted", permissions.stream().map(Enum::name).sorted().toList()
                )
        );
        log.info("Granted permissions {} to staffUserId={} in teacherId={}", permissions, staffUserId, teacherId);
        return toView(staff, updated);
    }

    @Transactional
    public StaffPermissionsView revokePermissions(UUID teacherId, UUID staffUserId, Set<StaffPermission> permissions) {
        requireActiveTeacherSpace(teacherId);
        tenantDbSessionHelper.bindTransactionTenant(teacherId);
        TeacherStaff staff = findScopedStaffOrThrow(teacherId, staffUserId);

        if (!permissions.isEmpty()) {
            staffPermissionRepository.deleteByStaffIdAndPermissions(staff.getId(), permissions);
            staffPermissionRepository.flush();
        }

        Set<StaffPermission> updated = loadGrantedPermissions(staff.getId());
        auditTrailPublisher.publish(
                "STAFF_PERMISSION_REVOKED",
                "TEACHER_STAFF",
                staff.getId().toString(),
                Map.of(
                        "teacherId", teacherId.toString(),
                        "staffUserId", staffUserId.toString(),
                        "revoked", permissions.stream().map(Enum::name).sorted().toList()
                )
        );
        log.info("Revoked permissions {} from staffUserId={} in teacherId={}", permissions, staffUserId, teacherId);
        return toView(staff, updated);
    }

    @Transactional
    public StaffPermissionsView replacePermissions(UUID teacherId, UUID staffUserId, Set<StaffPermission> permissions) {
        requireActiveTeacherSpace(teacherId);
        tenantDbSessionHelper.bindTransactionTenant(teacherId);
        TeacherStaff staff = findScopedStaffOrThrow(teacherId, staffUserId);

        staffPermissionRepository.deleteAllByStaffId(staff.getId());
        for (StaffPermission perm : permissions) {
            staffPermissionRepository.save(StaffPermissionGrant.of(staff.getId(), perm));
        }
        staffPermissionRepository.flush();

        Set<StaffPermission> updated = loadGrantedPermissions(staff.getId());
        auditTrailPublisher.publish(
                "STAFF_PERMISSIONS_REPLACED",
                "TEACHER_STAFF",
                staff.getId().toString(),
                Map.of(
                        "teacherId", teacherId.toString(),
                        "staffUserId", staffUserId.toString(),
                        "permissions", updated.stream().map(Enum::name).sorted().toList()
                )
        );
        log.info("Replaced permissions for staffUserId={} in teacherId={} with {}", staffUserId, teacherId, updated);
        return toView(staff, updated);
    }

    @Transactional
    public StaffPermissionsView applyBundle(UUID teacherId, UUID staffUserId, PermissionBundle bundle, boolean merge) {
        StaffPermissionsView view = merge
                ? grantPermissions(teacherId, staffUserId, bundle.getPermissions())
                : replacePermissions(teacherId, staffUserId, bundle.getPermissions());
        auditTrailPublisher.publish(
                "STAFF_PERMISSION_BUNDLE_APPLIED",
                "TEACHER_STAFF",
                view.staffId().toString(),
                Map.of(
                        "teacherId", teacherId.toString(),
                        "staffUserId", staffUserId.toString(),
                        "bundle", bundle.name(),
                        "merge", merge
                )
        );
        return view;
    }

    private void requireActiveTeacherSpace(UUID teacherId) {
        TeacherProfile profile = teacherProfileRepository.findById(teacherId)
                .orElseThrow(() -> new BusinessException(ErrorCode.TEACHER_NOT_FOUND, "Teacher profile not found"));
        if (!profile.isActive()) {
            throw new BusinessException(ErrorCode.TEACHER_SUSPENDED, "Teacher space is suspended");
        }
    }

    private TeacherStaff findScopedStaffOrThrow(UUID teacherId, UUID staffUserId) {
        return teacherStaffRepository.findByTeacherIdAndStaffUserId(teacherId, staffUserId)
                .orElseThrow(() -> new BusinessException(ErrorCode.STAFF_NOT_FOUND, "Staff member not found in this teacher space"));
    }

    private Set<StaffPermission> loadGrantedPermissions(UUID staffId) {
        List<StaffPermissionGrant> grants = staffPermissionRepository.findAllByIdStaffId(staffId);
        if (grants.isEmpty()) {
            return Collections.emptySet();
        }
        EnumSet<StaffPermission> set = EnumSet.noneOf(StaffPermission.class);
        for (StaffPermissionGrant grant : grants) {
            set.add(grant.getPermission());
        }
        return Collections.unmodifiableSet(set);
    }

    private StaffPermissionsView toView(TeacherStaff staff, Set<StaffPermission> permissions) {
        return new StaffPermissionsView(
                staff.getId(),
                staff.getTeacherId(),
                staff.getStaffUserId(),
                staff.getStatus(),
                permissions
        );
    }
}
