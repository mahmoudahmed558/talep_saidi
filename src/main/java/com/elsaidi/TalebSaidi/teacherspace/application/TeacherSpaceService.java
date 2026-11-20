package com.elsaidi.TalebSaidi.teacherspace.application;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.security.TenantDatabaseSessionHelper;
import com.elsaidi.TalebSaidi.identity.api.UserAccountView;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.teacherspace.api.CreateTeacherSpaceRequest;
import com.elsaidi.TalebSaidi.teacherspace.api.PublicTeacherProfileView;
import com.elsaidi.TalebSaidi.teacherspace.api.TeacherProfileView;
import com.elsaidi.TalebSaidi.teacherspace.api.TeacherStaffView;
import com.elsaidi.TalebSaidi.teacherspace.api.UpdateTeacherLimitsRequest;
import com.elsaidi.TalebSaidi.teacherspace.api.UpdateTeacherProfileRequest;
import com.elsaidi.TalebSaidi.teacherspace.domain.TeacherProfile;
import com.elsaidi.TalebSaidi.teacherspace.domain.TeacherStaff;
import com.elsaidi.TalebSaidi.teacherspace.infrastructure.TeacherProfileRepository;
import com.elsaidi.TalebSaidi.teacherspace.infrastructure.TeacherStaffRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * Core tenant orchestration service for teacher space lifecycle (TEN-001)
 * and assistant membership linkage (TEN-002, BR-03).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TeacherSpaceService {

    private final TeacherProfileRepository teacherProfileRepository;
    private final TeacherStaffRepository teacherStaffRepository;
    private final UserLifecycleService userLifecycleService;
    private final TenantDatabaseSessionHelper tenantDbSessionHelper;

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
                request.maxStaff()
        );

        TeacherProfile saved = teacherProfileRepository.saveAndFlush(profile);
        log.info("Created teacher space tenant: teacherId={}, slug={}", saved.getUserId(), saved.getSlug());
        return toProfileView(saved);
    }

    @Transactional
    public TeacherProfileView activateTeacherSpace(UUID teacherId) {
        TeacherProfile profile = findTeacherProfileOrThrow(teacherId);
        profile.activate();
        TeacherProfile saved = teacherProfileRepository.saveAndFlush(profile);
        log.info("Activated teacher space tenant: teacherId={}", teacherId);
        return toProfileView(saved);
    }

    @Transactional
    public TeacherProfileView suspendTeacherSpace(UUID teacherId) {
        TeacherProfile profile = findTeacherProfileOrThrow(teacherId);
        profile.suspend();
        TeacherProfile saved = teacherProfileRepository.saveAndFlush(profile);
        log.warn("Suspended teacher space tenant: teacherId={}", teacherId);
        return toProfileView(saved);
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
        return toProfileView(saved);
    }

    @Transactional
    public TeacherProfileView updateTeacherLimits(UUID teacherId, UpdateTeacherLimitsRequest request) {
        TeacherProfile profile = findTeacherProfileOrThrow(teacherId);
        profile.updateLimits(request.maxStudents(), request.maxStaff());
        TeacherProfile saved = teacherProfileRepository.saveAndFlush(profile);
        log.info("Updated limits for teacher {}: maxStudents={}, maxStaff={}", teacherId, request.maxStudents(), request.maxStaff());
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
        return new PublicTeacherProfileView(
                profile.getUserId(),
                profile.getDisplayName(),
                profile.getSlug(),
                profile.getSubject(),
                profile.getBio()
        );
    }

    @Transactional
    public TeacherStaffView addStaffMember(UUID teacherId, UUID staffUserId) {
        tenantDbSessionHelper.bindTransactionTenant(teacherId);
        TeacherProfile profile = findTeacherProfileOrThrow(teacherId);
        if (!profile.isActive()) {
            throw new BusinessException(ErrorCode.TEACHER_SUSPENDED, "Cannot add staff to a suspended teacher space");
        }

        long currentStaffCount = teacherStaffRepository.countByTeacherId(teacherId);
        if (currentStaffCount >= profile.getMaxStaff()) {
            throw new BusinessException(ErrorCode.STAFF_LIMIT_EXCEEDED, "Teacher space has reached maximum staff limit of " + profile.getMaxStaff());
        }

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
            log.info("Added staff member: staffId={}, teacherId={}, staffUserId={}", saved.getId(), teacherId, staffUserId);
            return toStaffView(saved);
        } catch (DataIntegrityViolationException ex) {
            log.warn("Concurrent assignment conflict on staff_user_id={}: {}", staffUserId, ex.getMessage());
            throw new BusinessException(ErrorCode.STAFF_ALREADY_ASSIGNED, "Staff member is already bound to a teacher space");
        }
    }

    @Transactional
    public TeacherStaffView disableStaffMember(UUID teacherId, UUID staffUserId) {
        tenantDbSessionHelper.bindTransactionTenant(teacherId);
        TeacherStaff staff = findStaffOrThrow(teacherId, staffUserId);
        staff.disable();
        TeacherStaff saved = teacherStaffRepository.saveAndFlush(staff);
        log.info("Disabled staff member: teacherId={}, staffUserId={}", teacherId, staffUserId);
        return toStaffView(saved);
    }

    @Transactional
    public TeacherStaffView enableStaffMember(UUID teacherId, UUID staffUserId) {
        tenantDbSessionHelper.bindTransactionTenant(teacherId);
        TeacherStaff staff = findStaffOrThrow(teacherId, staffUserId);
        staff.enable();
        TeacherStaff saved = teacherStaffRepository.saveAndFlush(staff);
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

    private TeacherProfile findTeacherProfileOrThrow(UUID teacherId) {
        return teacherProfileRepository.findById(teacherId)
                .orElseThrow(() -> new BusinessException(ErrorCode.TEACHER_NOT_FOUND, "Teacher profile not found"));
    }

    private TeacherStaff findStaffOrThrow(UUID teacherId, UUID staffUserId) {
        return teacherStaffRepository.findByTeacherIdAndStaffUserId(teacherId, staffUserId)
                .orElseThrow(() -> new BusinessException(ErrorCode.STAFF_NOT_FOUND, "Staff member not found in this teacher space"));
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
                p.getCreatedAt()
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
