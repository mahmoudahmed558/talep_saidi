package com.elsaidi.TalebSaidi.teacherspace.application;

import com.elsaidi.TalebSaidi.common.api.PageResponse;
import com.elsaidi.TalebSaidi.common.audit.AuditTrailPublisher;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.common.security.StaffPermission;
import com.elsaidi.TalebSaidi.common.security.TenantDatabaseSessionHelper;
import com.elsaidi.TalebSaidi.identity.api.UserAccountView;
import com.elsaidi.TalebSaidi.identity.api.UserSummaryView;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.teacherspace.api.CreateTeacherSpaceRequest;
import com.elsaidi.TalebSaidi.teacherspace.api.InviteStaffRequest;
import com.elsaidi.TalebSaidi.teacherspace.api.OnboardTeacherRequest;
import com.elsaidi.TalebSaidi.teacherspace.api.PublicTeacherProfileView;
import com.elsaidi.TalebSaidi.teacherspace.api.TeacherAdminView;
import com.elsaidi.TalebSaidi.teacherspace.api.TeacherProfileView;
import com.elsaidi.TalebSaidi.teacherspace.api.TeacherStaffView;
import com.elsaidi.TalebSaidi.teacherspace.api.TeamMemberView;
import com.elsaidi.TalebSaidi.teacherspace.api.UpdateTeacherLimitsRequest;
import com.elsaidi.TalebSaidi.teacherspace.api.UpdateTeacherProfileRequest;
import com.elsaidi.TalebSaidi.teacherspace.domain.StaffPermissionGrant;
import com.elsaidi.TalebSaidi.teacherspace.domain.TeacherProfile;
import com.elsaidi.TalebSaidi.teacherspace.domain.TeacherStaff;
import com.elsaidi.TalebSaidi.teacherspace.domain.TeacherStatus;
import com.elsaidi.TalebSaidi.teacherspace.infrastructure.StaffPermissionRepository;
import com.elsaidi.TalebSaidi.teacherspace.infrastructure.TeacherProfileRepository;
import com.elsaidi.TalebSaidi.teacherspace.infrastructure.TeacherStaffRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Core tenant orchestration service for teacher space lifecycle (TEN-001),
 * assistant membership linkage (TEN-002, BR-03), team onboarding & audit (TEN-005),
 * and server-side quota enforcement (TEN-006).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TeacherSpaceService {

    private final TeacherProfileRepository teacherProfileRepository;
    private final TeacherStaffRepository teacherStaffRepository;
    private final StaffPermissionRepository staffPermissionRepository;
    private final UserLifecycleService userLifecycleService;
    private final PasswordHashService passwordHashService;
    private final StaffPermissionService staffPermissionService;
    private final TeacherQuotaService teacherQuotaService;
    private final TenantDatabaseSessionHelper tenantDbSessionHelper;
    private final AuditTrailPublisher auditTrailPublisher;

    @Transactional
    public TeacherProfileView createTeacherSpace(CreateTeacherSpaceRequest request) {
        UserAccountView account = userLifecycleService.getById(request.userId());
        if (account.role() != UserRole.TEACHER) {
            throw new BusinessException(ErrorCode.USER_NOT_TEACHER, "User must have TEACHER role to establish a teacher space");
        }

        if (teacherProfileRepository.existsByUserId(request.userId())) {
            throw new BusinessException(ErrorCode.ACCOUNT_STATE_INVALID, "Teacher profile already exists for this user account");
        }

        String normalizedSlug = TeacherProfile.normalizeAndValidateSlug(request.slug());
        if (teacherProfileRepository.existsBySlug(normalizedSlug)) {
            throw new BusinessException(ErrorCode.TEACHER_SLUG_ALREADY_EXISTS, "Slug '" + normalizedSlug + "' is already in use");
        }

        TeacherProfile profile = TeacherProfile.create(
                request.userId(),
                request.displayName(),
                normalizedSlug,
                request.subject(),
                request.bio(),
                request.maxStudents(),
                request.maxStaff(),
                request.maxVideoAssets(),
                request.maxVideoMinutes()
        );

        TeacherProfile saved = teacherProfileRepository.saveAndFlush(profile);
        auditTrailPublisher.publish(
                "TEACHER_SPACE_CREATED",
                "TEACHER_PROFILE",
                saved.getUserId().toString(),
                Map.of("slug", saved.getSlug(), "maxStudents", saved.getMaxStudents(), "maxStaff", saved.getMaxStaff())
        );
        log.info("Created teacher space tenant: teacherId={}, slug={}", saved.getUserId(), saved.getSlug());
        return toProfileView(saved);
    }

    @Transactional(readOnly = true)
    public PageResponse<TeacherAdminView> listTeacherSpaces(TeacherStatus status, String query, int page, int size) {
        int boundedPage = Math.max(0, page);
        int boundedSize = Math.max(1, Math.min(size, 100));
        Pageable pageable = PageRequest.of(boundedPage, boundedSize, Sort.by(Sort.Direction.DESC, "createdAt"));

        String cleanQuery = (query != null && !query.isBlank()) ? query.trim() : null;
        String pattern = (cleanQuery != null) ? "%" + cleanQuery.toLowerCase() + "%" : null;
        Page<TeacherProfile> profilesPage;
        if (status != null && pattern != null) {
            profilesPage = teacherProfileRepository.searchByStatusAndPattern(status, pattern, pageable);
        } else if (status != null) {
            profilesPage = teacherProfileRepository.findByStatus(status, pageable);
        } else if (pattern != null) {
            profilesPage = teacherProfileRepository.searchByPattern(pattern, pageable);
        } else {
            profilesPage = teacherProfileRepository.findAll(pageable);
        }

        List<UUID> userIds = profilesPage.getContent().stream().map(TeacherProfile::getUserId).toList();
        Map<UUID, UserSummaryView> summaries = userLifecycleService.getSummariesByIds(userIds);

        List<TeacherAdminView> items = profilesPage.getContent().stream().map(profile -> {
            UserSummaryView summary = summaries.get(profile.getUserId());
            String fullName = summary != null ? summary.fullName() : profile.getDisplayName();
            String maskedPhone = summary != null ? summary.maskedPhone() : null;
            var usage = teacherQuotaService.getQuotaUsage(profile.getUserId());
            long usedMinutes = (usage.usedVideoSeconds() + 59) / 60;
            return new TeacherAdminView(
                    profile.getUserId(),
                    fullName,
                    maskedPhone,
                    null,
                    profile.getDisplayName(),
                    profile.getSlug(),
                    profile.getSubject(),
                    profile.getBio(),
                    profile.getStatus(),
                    profile.getMaxStudents(),
                    profile.getMaxStaff(),
                    profile.getMaxVideoAssets(),
                    profile.getMaxVideoMinutes(),
                    profile.getCreatedAt(),
                    usage.usedStudents(),
                    usage.usedStaff(),
                    usage.usedVideoAssets(),
                    usedMinutes
            );
        }).toList();

        return PageResponse.<TeacherAdminView>builder()
                .items(items)
                .page(profilesPage.getNumber())
                .size(profilesPage.getSize())
                .totalElements(profilesPage.getTotalElements())
                .totalPages(profilesPage.getTotalPages())
                .first(profilesPage.isFirst())
                .last(profilesPage.isLast())
                .build();
    }

    @Transactional
    public TeacherProfileView onboardTeacher(OnboardTeacherRequest request, AuthenticatedUser actor) {
        String normalizedPhone = com.elsaidi.TalebSaidi.identity.domain.PhoneNormalizer.normalize(request.phone());
        String normalizedSlug = TeacherProfile.normalizeAndValidateSlug(request.slug());

        if (teacherProfileRepository.existsBySlug(normalizedSlug)) {
            throw new BusinessException(ErrorCode.TEACHER_SLUG_ALREADY_EXISTS, "Slug '" + normalizedSlug + "' is already in use");
        }

        String passwordHash = passwordHashService.hash(request.password());
        UserAccountView account = userLifecycleService.createAccount(
                normalizedPhone,
                request.email(),
                passwordHash,
                request.fullName(),
                UserRole.TEACHER,
                true
        );

        int maxStudents = request.maxStudents() != null ? request.maxStudents() : TeacherProfile.DEFAULT_MAX_STUDENTS;
        int maxStaff = request.maxStaff() != null ? request.maxStaff() : TeacherProfile.DEFAULT_MAX_STAFF;
        int maxVideoAssets = request.maxVideoAssets() != null ? request.maxVideoAssets() : TeacherProfile.DEFAULT_MAX_VIDEO_ASSETS;
        int maxVideoMinutes = request.maxVideoMinutes() != null ? request.maxVideoMinutes() : TeacherProfile.DEFAULT_MAX_VIDEO_MINUTES;

        TeacherProfile profile = TeacherProfile.create(
                account.id(),
                request.fullName(),
                normalizedSlug,
                request.subject(),
                request.bio(),
                maxStudents,
                maxStaff,
                maxVideoAssets,
                maxVideoMinutes
        );

        TeacherProfile saved = teacherProfileRepository.saveAndFlush(profile);

        auditTrailPublisher.publishAs(
                actor != null ? actor.userId() : null,
                actor != null ? actor.role() : "SUPER_ADMIN",
                "TEACHER_ACCOUNT_ONBOARDED",
                "TEACHER_PROFILE",
                saved.getUserId().toString(),
                Map.of(
                        "slug", saved.getSlug(),
                        "phone", com.elsaidi.TalebSaidi.identity.domain.PhoneNormalizer.maskSafe(normalizedPhone),
                        "maxStudents", saved.getMaxStudents(),
                        "maxStaff", saved.getMaxStaff()
                )
        );

        log.info("Super Admin onboarded new teacher: teacherId={}, slug={}", saved.getUserId(), saved.getSlug());
        return toProfileView(saved);
    }

    @Transactional
    public TeacherProfileView activateTeacherSpace(UUID teacherId, AuthenticatedUser actor) {
        TeacherProfile profile = findTeacherProfileOrThrow(teacherId);
        TeacherStatus previousStatus = profile.getStatus();
        profile.activate();
        TeacherProfile saved = teacherProfileRepository.saveAndFlush(profile);

        userLifecycleService.reactivateAccount(teacherId);

        auditTrailPublisher.publishAs(
                actor != null ? actor.userId() : null,
                actor != null ? actor.role() : "SUPER_ADMIN",
                "TEACHER_SPACE_ACTIVATED",
                "TEACHER_PROFILE",
                teacherId.toString(),
                Map.of(
                        "previousStatus", previousStatus.name(),
                        "newStatus", TeacherStatus.ACTIVE.name()
                )
        );
        log.info("Activated teacher space tenant: teacherId={}", teacherId);
        return toProfileView(saved);
    }

    @Transactional
    public TeacherProfileView activateTeacherSpace(UUID teacherId) {
        return activateTeacherSpace(teacherId, null);
    }

    @Transactional
    public TeacherProfileView suspendTeacherSpace(UUID teacherId, String reason, AuthenticatedUser actor) {
        TeacherProfile profile = findTeacherProfileOrThrow(teacherId);
        TeacherStatus previousStatus = profile.getStatus();
        profile.suspend();
        TeacherProfile saved = teacherProfileRepository.saveAndFlush(profile);

        userLifecycleService.suspendAccount(teacherId);

        String operationalReason = (reason != null && !reason.isBlank()) ? reason.trim() : "Super Admin administrative suspension";
        auditTrailPublisher.publishAs(
                actor != null ? actor.userId() : null,
                actor != null ? actor.role() : "SUPER_ADMIN",
                "TEACHER_SPACE_SUSPENDED",
                "TEACHER_PROFILE",
                teacherId.toString(),
                Map.of(
                        "previousStatus", previousStatus.name(),
                        "newStatus", TeacherStatus.SUSPENDED.name(),
                        "reason", operationalReason
                )
        );
        log.warn("Suspended teacher space tenant: teacherId={}, reason={}", teacherId, operationalReason);
        return toProfileView(saved);
    }

    @Transactional
    public TeacherProfileView suspendTeacherSpace(UUID teacherId) {
        return suspendTeacherSpace(teacherId, "Super Admin administrative suspension", null);
    }

    @Transactional
    public TeacherProfileView updateTeacherProfile(UUID teacherId, UpdateTeacherProfileRequest request) {
        tenantDbSessionHelper.bindTransactionTenant(teacherId);
        TeacherProfile profile = findTeacherProfileOrThrow(teacherId);
        if (!profile.isActive()) {
            throw new BusinessException(ErrorCode.TEACHER_SUSPENDED, "Cannot update a suspended teacher space");
        }
        profile.updateProfile(request.displayName(), request.subject(), request.bio());
        TeacherProfile saved = teacherProfileRepository.saveAndFlush(profile);
        auditTrailPublisher.publish("TEACHER_PROFILE_UPDATED", "TEACHER_PROFILE", teacherId.toString(), Map.of());
        return toProfileView(saved);
    }

    @Transactional
    public TeacherProfileView updateTeacherLimits(UUID teacherId, UpdateTeacherLimitsRequest request) {
        TeacherProfile profile = findTeacherProfileOrThrow(teacherId);
        profile.updateLimits(
                request.maxStudents(),
                request.maxStaff(),
                request.maxVideoAssets(),
                request.maxVideoMinutes()
        );
        TeacherProfile saved = teacherProfileRepository.saveAndFlush(profile);
        auditTrailPublisher.publish(
                "TEACHER_LIMITS_UPDATED",
                "TEACHER_PROFILE",
                teacherId.toString(),
                Map.of(
                        "maxStudents", saved.getMaxStudents(),
                        "maxStaff", saved.getMaxStaff(),
                        "maxVideoAssets", saved.getMaxVideoAssets(),
                        "maxVideoMinutes", saved.getMaxVideoMinutes()
                )
        );
        log.info("Updated limits for teacher {}: maxStudents={}, maxStaff={}, maxVideoAssets={}, maxVideoMinutes={}",
                teacherId, saved.getMaxStudents(), saved.getMaxStaff(), saved.getMaxVideoAssets(), saved.getMaxVideoMinutes());
        return toProfileView(saved);
    }

    @Transactional(readOnly = true)
    public TeacherProfileView getTeacherProfile(UUID teacherId) {
        TeacherProfile profile = findTeacherProfileOrThrow(teacherId);
        return toProfileView(profile);
    }

    @Transactional(readOnly = true)
    public TeacherProfileView getTeacherProfileBySlug(String slug) {
        String normalizedSlug = TeacherProfile.normalizeAndValidateSlug(slug);
        TeacherProfile profile = teacherProfileRepository.findBySlug(normalizedSlug)
                .orElseThrow(() -> new BusinessException(ErrorCode.TEACHER_NOT_FOUND, "Teacher not found with slug: " + normalizedSlug));
        return toProfileView(profile);
    }

    @Transactional(readOnly = true)
    public PublicTeacherProfileView getPublicTeacherProfileBySlug(String slug) {
        String normalizedSlug = TeacherProfile.normalizeAndValidateSlug(slug);
        TeacherProfile profile = teacherProfileRepository.findBySlug(normalizedSlug)
                .orElseThrow(() -> new BusinessException(ErrorCode.TEACHER_NOT_FOUND, "Teacher not found with slug: " + normalizedSlug));
        if (!profile.isActive()) {
            throw new BusinessException(ErrorCode.TEACHER_NOT_FOUND, "Teacher not found or space is inactive");
        }
        String avatarKey = resolveUserAvatarKey(profile.getUserId());
        return new PublicTeacherProfileView(
                profile.getUserId(),
                profile.getDisplayName(),
                profile.getSlug(),
                profile.getSubject(),
                profile.getBio(),
                avatarKey
        );
    }

    @Transactional(readOnly = true)
    public PublicTeacherProfileView getPublicTeacherProfile(UUID teacherId) {
        TeacherProfile profile = teacherProfileRepository.findById(teacherId)
                .orElseThrow(() -> new BusinessException(ErrorCode.TEACHER_NOT_FOUND, "Teacher not found: " + teacherId));
        if (!profile.isActive()) {
            throw new BusinessException(ErrorCode.TEACHER_NOT_FOUND, "Teacher space is inactive: " + teacherId);
        }
        String avatarKey = resolveUserAvatarKey(profile.getUserId());
        return new PublicTeacherProfileView(
                profile.getUserId(),
                profile.getDisplayName(),
                profile.getSlug(),
                profile.getSubject(),
                profile.getBio(),
                avatarKey
        );
    }

    @Transactional(readOnly = true)
    public List<UUID> findActiveTeacherIdsBySubject(String subject) {
        if (subject == null || subject.isBlank()) {
            return teacherProfileRepository.findAllActiveTeacherIds();
        }
        return teacherProfileRepository.findActiveTeacherIdsBySubject(subject.trim());
    }

    @Transactional(readOnly = true)
    public List<UUID> findAllActiveTeacherIds() {
        return teacherProfileRepository.findAllActiveTeacherIds();
    }

    @Transactional(readOnly = true)
    public Map<UUID, PublicTeacherProfileView> getActiveTeacherProfiles(Collection<UUID> teacherIds) {
        if (teacherIds == null || teacherIds.isEmpty()) {
            return Map.of();
        }
        return teacherProfileRepository.findActiveTeachersByIds(teacherIds).stream()
                .collect(Collectors.toMap(
                        TeacherProfile::getUserId,
                        p -> new PublicTeacherProfileView(
                                p.getUserId(),
                                p.getDisplayName(),
                                p.getSlug(),
                                p.getSubject(),
                                p.getBio()
                        )
                ));
    }

    @Transactional
    public TeacherStaffView addStaffMember(UUID teacherId, UUID staffUserId) {
        teacherQuotaService.assertCanAddStaff(teacherId);

        UserAccountView staffAccount = userLifecycleService.getById(staffUserId);
        if (staffAccount.role() != UserRole.MODERATOR) {
            throw new BusinessException(ErrorCode.INVALID_STAFF_ROLE, "Assigned staff member must have MODERATOR role");
        }

        if (teacherStaffRepository.existsByStaffUserId(staffUserId)) {
            throw new BusinessException(ErrorCode.STAFF_ALREADY_ASSIGNED, "Staff member is already bound to a teacher space");
        }

        TeacherStaff staff = TeacherStaff.create(teacherId, staffUserId);
        try {
            TeacherStaff saved = teacherStaffRepository.saveAndFlush(staff);
            auditTrailPublisher.publish(
                    "STAFF_ADDED",
                    "TEACHER_STAFF",
                    saved.getId().toString(),
                    Map.of("teacherId", teacherId.toString(), "staffUserId", staffUserId.toString())
            );
            log.info("Added staff member: staffId={}, teacherId={}, staffUserId={}", saved.getId(), teacherId, staffUserId);
            return toStaffView(saved);
        } catch (DataIntegrityViolationException ex) {
            log.warn("Concurrent assignment conflict on staff_user_id={}: {}", staffUserId, ex.getMessage());
            throw new BusinessException(ErrorCode.STAFF_ALREADY_ASSIGNED, "Staff member is already bound to a teacher space");
        }
    }

    @Transactional
    public TeamMemberView inviteStaffMember(UUID teacherId, InviteStaffRequest request) {
        teacherQuotaService.assertCanAddStaff(teacherId);

        String normalizedPhone = com.elsaidi.TalebSaidi.identity.domain.PhoneNormalizer.normalize(request.phone());
        String passwordHash = passwordHashService.hash(request.temporaryPassword());
        UserAccountView createdUser = userLifecycleService.createAccount(
                normalizedPhone,
                request.email(),
                passwordHash,
                request.fullName(),
                UserRole.MODERATOR,
                true
        );

        TeacherStaff staff = teacherStaffRepository.saveAndFlush(TeacherStaff.create(teacherId, createdUser.id()));

        Set<StaffPermission> initialPermissions = EnumSet.noneOf(StaffPermission.class);
        if (request.bundle() != null) {
            initialPermissions.addAll(request.bundle().getPermissions());
        }
        if (request.permissions() != null && !request.permissions().isEmpty()) {
            initialPermissions.addAll(request.permissions());
        }
        if (!initialPermissions.isEmpty()) {
            staffPermissionService.grantPermissions(teacherId, createdUser.id(), initialPermissions);
        }

        auditTrailPublisher.publish(
                "STAFF_INVITED",
                "TEACHER_STAFF",
                staff.getId().toString(),
                Map.of(
                        "teacherId", teacherId.toString(),
                        "staffUserId", createdUser.id().toString(),
                        "maskedPhone", createdUser.maskedPhone(),
                        "permissions", initialPermissions.stream().map(Enum::name).sorted().toList()
                )
        );
        log.info("Invited and bound new assistant staffId={} staffUserId={} to teacherId={}",
                staff.getId(), createdUser.id(), teacherId);

        return new TeamMemberView(
                staff.getId(),
                staff.getTeacherId(),
                createdUser.id(),
                createdUser.fullName(),
                createdUser.maskedPhone(),
                staff.getStatus(),
                Collections.unmodifiableSet(initialPermissions),
                staff.getCreatedAt()
        );
    }

    @Transactional
    public TeacherStaffView disableStaffMember(UUID teacherId, UUID staffUserId) {
        tenantDbSessionHelper.bindTransactionTenant(teacherId);
        TeacherStaff staff = findStaffOrThrow(teacherId, staffUserId);
        staff.disable();
        TeacherStaff saved = teacherStaffRepository.saveAndFlush(staff);
        auditTrailPublisher.publish(
                "STAFF_DISABLED",
                "TEACHER_STAFF",
                saved.getId().toString(),
                Map.of("teacherId", teacherId.toString(), "staffUserId", staffUserId.toString())
        );
        log.info("Disabled staff member: teacherId={}, staffUserId={}", teacherId, staffUserId);
        return toStaffView(saved);
    }

    @Transactional
    public TeacherStaffView enableStaffMember(UUID teacherId, UUID staffUserId) {
        tenantDbSessionHelper.bindTransactionTenant(teacherId);
        TeacherStaff staff = findStaffOrThrow(teacherId, staffUserId);
        staff.enable();
        TeacherStaff saved = teacherStaffRepository.saveAndFlush(staff);
        auditTrailPublisher.publish(
                "STAFF_ENABLED",
                "TEACHER_STAFF",
                saved.getId().toString(),
                Map.of("teacherId", teacherId.toString(), "staffUserId", staffUserId.toString())
        );
        log.info("Enabled staff member: teacherId={}, staffUserId={}", teacherId, staffUserId);
        return toStaffView(saved);
    }

    @Transactional(readOnly = true)
    public List<TeacherStaffView> listStaffMembers(UUID teacherId) {
        tenantDbSessionHelper.bindTransactionTenant(teacherId);
        findTeacherProfileOrThrow(teacherId);
        return teacherStaffRepository.findAllByTeacherId(teacherId).stream()
                .map(this::toStaffView)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<TeamMemberView> listTeamMembers(UUID teacherId) {
        tenantDbSessionHelper.bindTransactionTenant(teacherId);
        findTeacherProfileOrThrow(teacherId);

        List<TeacherStaff> staffRows = teacherStaffRepository.findAllByTeacherId(teacherId);
        if (staffRows.isEmpty()) {
            return List.of();
        }

        List<UUID> staffIds = staffRows.stream().map(TeacherStaff::getId).toList();
        List<UUID> staffUserIds = staffRows.stream().map(TeacherStaff::getStaffUserId).toList();

        Map<UUID, UserSummaryView> userSummaries = userLifecycleService.getSummariesByIds(staffUserIds);
        Map<UUID, Set<StaffPermission>> permissionsByStaffId = new HashMap<>();
        for (StaffPermissionGrant grant : staffPermissionRepository.findAllByIdStaffIdIn(staffIds)) {
            permissionsByStaffId
                    .computeIfAbsent(grant.getStaffId(), k -> EnumSet.noneOf(StaffPermission.class))
                    .add(grant.getPermission());
        }

        return staffRows.stream().map(row -> {
            UserSummaryView userSummary = userSummaries.get(row.getStaffUserId());
            String fullName = userSummary != null ? userSummary.fullName() : "";
            String maskedPhone = userSummary != null ? userSummary.maskedPhone() : "";
            Set<StaffPermission> perms = permissionsByStaffId.getOrDefault(row.getId(), Collections.emptySet());
            return new TeamMemberView(
                    row.getId(),
                    row.getTeacherId(),
                    row.getStaffUserId(),
                    fullName,
                    maskedPhone,
                    row.getStatus(),
                    Collections.unmodifiableSet(perms),
                    row.getCreatedAt()
            );
        }).toList();
    }

    private TeacherProfile findTeacherProfileOrThrow(UUID teacherId) {
        return teacherProfileRepository.findById(teacherId)
                .orElseThrow(() -> new BusinessException(ErrorCode.TEACHER_NOT_FOUND, "Teacher profile not found"));
    }

    private TeacherStaff findStaffOrThrow(UUID teacherId, UUID staffUserId) {
        return teacherStaffRepository.findByTeacherIdAndStaffUserId(teacherId, staffUserId)
                .orElseThrow(() -> new BusinessException(ErrorCode.STAFF_NOT_FOUND, "Staff member not found in this teacher space"));
    }

    private String resolveUserAvatarKey(UUID userId) {
        try {
            return userLifecycleService.getById(userId).avatarKey();
        } catch (Exception ex) {
            return null;
        }
    }

    private TeacherProfileView toProfileView(TeacherProfile p) {
        return new TeacherProfileView(
                p.getUserId(),
                p.getDisplayName(),
                p.getSlug(),
                p.getSubject(),
                p.getBio(),
                p.getStatus(),
                p.getMaxStudents(),
                p.getMaxStaff(),
                p.getMaxVideoAssets(),
                p.getMaxVideoMinutes(),
                p.getCreatedAt(),
                resolveUserAvatarKey(p.getUserId())
        );
    }

    private TeacherStaffView toStaffView(TeacherStaff s) {
        return new TeacherStaffView(
                s.getId(),
                s.getTeacherId(),
                s.getStaffUserId(),
                s.getStatus(),
                s.getCreatedAt()
        );
    }
}
