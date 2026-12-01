package com.elsaidi.TalebSaidi.teacherspace.application;

import com.elsaidi.TalebSaidi.common.audit.AuditTrailPublisher;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.common.security.TeacherQuotaGuard;
import com.elsaidi.TalebSaidi.common.security.TenantDatabaseSessionHelper;
import com.elsaidi.TalebSaidi.teacherspace.api.TeacherQuotaUsageView;
import com.elsaidi.TalebSaidi.teacherspace.api.UpdateTeacherQuotasRequest;
import com.elsaidi.TalebSaidi.teacherspace.domain.TeacherProfile;
import com.elsaidi.TalebSaidi.teacherspace.infrastructure.JdbcTeacherQuotaRepository;
import com.elsaidi.TalebSaidi.teacherspace.infrastructure.TeacherProfileRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Server-side quota enforcement and live consumption telemetry for teacher spaces (TEN-006, ADM-003).
 * Acquires row-level {@code PESSIMISTIC_WRITE} lock on {@code teacher_profiles} before mutating quotas
 * so concurrent requests cannot race past configured ceilings.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TeacherQuotaService implements TeacherQuotaGuard {

    private final TeacherProfileRepository teacherProfileRepository;
    private final JdbcTeacherQuotaRepository quotaRepository;
    private final TenantDatabaseSessionHelper tenantDbSessionHelper;
    private final AuditTrailPublisher auditTrailPublisher;

    @Override
    @Transactional
    public void assertCanAddStaff(UUID teacherId) {
        tenantDbSessionHelper.bindTransactionTenant(teacherId);
        TeacherProfile profile = lockActiveProfileOrThrow(teacherId);
        long currentStaff = quotaRepository.countStaff(teacherId);
        if (currentStaff >= profile.getMaxStaff()) {
            log.warn("Staff quota exceeded for teacherId={}: used={} max={}",
                    teacherId, currentStaff, profile.getMaxStaff());
            throw new BusinessException(
                    ErrorCode.STAFF_LIMIT_EXCEEDED,
                    "Teacher space has reached maximum staff limit of " + profile.getMaxStaff()
            );
        }
    }

    @Override
    @Transactional
    public void assertCanEnrollNewStudent(UUID teacherId, UUID studentId) {
        tenantDbSessionHelper.bindTransactionTenant(teacherId);
        TeacherProfile profile = lockActiveProfileOrThrow(teacherId);
        if (quotaRepository.isStudentAlreadyCountedInTeacherSpace(teacherId, studentId)) {
            // Re-enrolling an existing student into another course of the same teacher consumes 0 new student seats
            return;
        }
        long currentStudents = quotaRepository.countDistinctEnrolledStudents(teacherId);
        if (currentStudents >= profile.getMaxStudents()) {
            log.warn("Student quota exceeded for teacherId={}: used={} max={}",
                    teacherId, currentStudents, profile.getMaxStudents());
            throw new BusinessException(
                    ErrorCode.STUDENT_QUOTA_EXCEEDED,
                    "Teacher space has reached maximum student limit of " + profile.getMaxStudents()
            );
        }
    }

    @Override
    @Transactional
    public void assertCanUploadVideo(UUID teacherId, int additionalDurationSec) {
        if (additionalDurationSec < 0) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "additionalDurationSec cannot be negative");
        }
        tenantDbSessionHelper.bindTransactionTenant(teacherId);
        TeacherProfile profile = lockActiveProfileOrThrow(teacherId);
        JdbcTeacherQuotaRepository.VideoUsageSnapshot usage = quotaRepository.summarizeVideoUsage(teacherId);

        if (usage.assetCount() >= profile.getMaxVideoAssets()) {
            log.warn("Video asset count quota exceeded for teacherId={}: used={} max={}",
                    teacherId, usage.assetCount(), profile.getMaxVideoAssets());
            throw new BusinessException(
                    ErrorCode.VIDEO_QUOTA_EXCEEDED,
                    "Teacher space has reached maximum video assets limit of " + profile.getMaxVideoAssets()
            );
        }

        long maxVideoSeconds = (long) profile.getMaxVideoMinutes() * 60L;
        if (usage.totalSeconds() + additionalDurationSec > maxVideoSeconds) {
            log.warn("Video duration quota exceeded for teacherId={}: usedSec={} additionalSec={} maxSec={}",
                    teacherId, usage.totalSeconds(), additionalDurationSec, maxVideoSeconds);
            throw new BusinessException(
                    ErrorCode.VIDEO_QUOTA_EXCEEDED,
                    "Teacher space has reached maximum video duration limit of " + profile.getMaxVideoMinutes() + " minutes"
            );
        }
    }

    @Transactional(readOnly = true)
    public TeacherQuotaUsageView getQuotaUsage(UUID teacherId) {
        tenantDbSessionHelper.bindTransactionTenant(teacherId);
        TeacherProfile profile = teacherProfileRepository.findById(teacherId)
                .orElseThrow(() -> new BusinessException(ErrorCode.TEACHER_NOT_FOUND, "Teacher profile not found"));

        long usedStaff = quotaRepository.countStaff(teacherId);
        long usedStudents = quotaRepository.countDistinctEnrolledStudents(teacherId);
        JdbcTeacherQuotaRepository.VideoUsageSnapshot videoUsage = quotaRepository.summarizeVideoUsage(teacherId);

        return new TeacherQuotaUsageView(
                profile.getUserId(),
                profile.getMaxStudents(),
                usedStudents,
                profile.getMaxStaff(),
                usedStaff,
                profile.getMaxVideoAssets(),
                videoUsage.assetCount(),
                profile.getMaxVideoMinutes(),
                videoUsage.totalSeconds()
        );
    }

    /**
     * Updates tenant quota limits for an existing teacher space (ADM-003).
     * Locks the profile row via {@code PESSIMISTIC_WRITE}, validates against current live consumption
     * to prevent nonsensical reductions below active usage, persists changes, and logs an append-only audit trail.
     */
    @Transactional(noRollbackFor = BusinessException.class)
    public TeacherQuotaUsageView updateTeacherQuotas(
            UUID teacherId,
            UpdateTeacherQuotasRequest request,
            AuthenticatedUser actor) {
        tenantDbSessionHelper.bindTransactionTenant(teacherId);
        TeacherProfile profile = teacherProfileRepository.findByUserIdForUpdate(teacherId)
                .orElseThrow(() -> new BusinessException(ErrorCode.TEACHER_NOT_FOUND, "Teacher space not found"));

        // Validate nonsensical quota reductions below currently consumed resources (ADM-003)
        long currentStaff = quotaRepository.countStaff(teacherId);
        if (request.maxStaff() < currentStaff) {
            throw new BusinessException(ErrorCode.QUOTA_INVALID_VALUE,
                    "New maxStaff limit (" + request.maxStaff() + ") cannot be less than currently active staff (" + currentStaff + ")");
        }

        long currentStudents = quotaRepository.countDistinctEnrolledStudents(teacherId);
        if (request.maxStudents() < currentStudents) {
            throw new BusinessException(ErrorCode.QUOTA_INVALID_VALUE,
                    "New maxStudents limit (" + request.maxStudents() + ") cannot be less than currently enrolled students (" + currentStudents + ")");
        }

        JdbcTeacherQuotaRepository.VideoUsageSnapshot videoUsage = quotaRepository.summarizeVideoUsage(teacherId);
        if (request.maxVideoAssets() < videoUsage.assetCount()) {
            throw new BusinessException(ErrorCode.QUOTA_INVALID_VALUE,
                    "New maxVideoAssets limit (" + request.maxVideoAssets() + ") cannot be less than currently active video assets (" + videoUsage.assetCount() + ")");
        }

        long consumedMinutes = (videoUsage.totalSeconds() + 59) / 60;
        if (request.maxVideoMinutes() < consumedMinutes) {
            throw new BusinessException(ErrorCode.QUOTA_INVALID_VALUE,
                    "New maxVideoMinutes limit (" + request.maxVideoMinutes() + ") cannot be less than currently consumed video minutes (" + consumedMinutes + ")");
        }

        int oldMaxStudents = profile.getMaxStudents();
        int oldMaxStaff = profile.getMaxStaff();
        int oldMaxVideoAssets = profile.getMaxVideoAssets();
        int oldMaxVideoMinutes = profile.getMaxVideoMinutes();

        profile.updateLimits(
                request.maxStudents(),
                request.maxStaff(),
                request.maxVideoAssets(),
                request.maxVideoMinutes()
        );
        teacherProfileRepository.save(profile);

        Map<String, Object> meta = new HashMap<>();
        meta.put("teacherId", teacherId.toString());
        meta.put("oldMaxStudents", oldMaxStudents);
        meta.put("newMaxStudents", request.maxStudents());
        meta.put("oldMaxStaff", oldMaxStaff);
        meta.put("newMaxStaff", request.maxStaff());
        meta.put("oldMaxVideoAssets", oldMaxVideoAssets);
        meta.put("newMaxVideoAssets", request.maxVideoAssets());
        meta.put("oldMaxVideoMinutes", oldMaxVideoMinutes);
        meta.put("newMaxVideoMinutes", request.maxVideoMinutes());
        meta.put("reason", request.reason());

        auditTrailPublisher.publishAs(actor.userId(), actor.role(), "TEACHER_QUOTA_UPDATED", "TEACHER_SPACE", teacherId.toString(), meta);
        log.info("Teacher quotas updated by actorId={} for teacherId={}: students={}/{} staff={}/{} assets={}/{} minutes={}/{}",
                actor.userId(), teacherId,
                oldMaxStudents, request.maxStudents(),
                oldMaxStaff, request.maxStaff(),
                oldMaxVideoAssets, request.maxVideoAssets(),
                oldMaxVideoMinutes, request.maxVideoMinutes());

        return new TeacherQuotaUsageView(
                profile.getUserId(),
                profile.getMaxStudents(),
                currentStudents,
                profile.getMaxStaff(),
                currentStaff,
                profile.getMaxVideoAssets(),
                videoUsage.assetCount(),
                profile.getMaxVideoMinutes(),
                videoUsage.totalSeconds()
        );
    }

    private TeacherProfile lockActiveProfileOrThrow(UUID teacherId) {
        TeacherProfile profile = teacherProfileRepository.findByUserIdForUpdate(teacherId)
                .orElseThrow(() -> new BusinessException(ErrorCode.TEACHER_NOT_FOUND, "Teacher profile not found"));
        if (!profile.isActive()) {
            throw new BusinessException(ErrorCode.TEACHER_SUSPENDED, "Teacher space is suspended");
        }
        return profile;
    }
}
