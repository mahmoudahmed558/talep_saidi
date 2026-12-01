package com.elsaidi.TalebSaidi.identity.domain;

import com.elsaidi.TalebSaidi.common.domain.BaseEntity;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Core identity aggregate root mapped to {@code users} in V001__identity.sql.
 * Enforces phone normalization, lifecycle state transitions, role constraints,
 * and PII erasure upon account deletion (D-012).
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "users")
public class User extends BaseEntity {

    @Column(name = "phone", nullable = false, length = 20, unique = true)
    private String phone;

    @Column(name = "email", length = 254)
    private String email;

    @Column(name = "password_hash", nullable = false, length = 100)
    private String passwordHash;

    @Column(name = "full_name", nullable = false, length = 120)
    private String fullName;

    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, length = 20)
    private UserRole role;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private UserStatus status = UserStatus.PENDING;

    @Column(name = "phone_verified_at")
    private Instant phoneVerifiedAt;

    @Column(name = "failed_login_count", nullable = false)
    private int failedLoginCount = 0;

    @Column(name = "locked_until")
    private Instant lockedUntil;

    @Column(name = "active_session_id")
    private UUID activeSessionId;

    @Column(name = "avatar_key", length = 300)
    private String avatarKey;

    @OneToOne(mappedBy = "user", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    private StudentProfile studentProfile;

    private User(
            String phone,
            String email,
            String passwordHash,
            String fullName,
            UserRole role,
            UserStatus status,
            Instant phoneVerifiedAt) {
        this.phone = PhoneNormalizer.normalize(phone);
        this.email = normalizeEmail(email);
        this.passwordHash = requireNonBlank(passwordHash, "passwordHash");
        this.fullName = requireNonBlank(fullName, "fullName");
        this.role = Objects.requireNonNull(role, "role must not be null");
        this.status = Objects.requireNonNull(status, "status must not be null");
        this.phoneVerifiedAt = phoneVerifiedAt;
        this.failedLoginCount = 0;
    }

    /**
     * Creates a new account in {@link UserStatus#PENDING} state requiring OTP verification.
     */
    public static User createPending(String rawPhone, String email, String passwordHash, String fullName, UserRole role) {
        return new User(rawPhone, email, passwordHash, fullName, role, UserStatus.PENDING, null);
    }

    /**
     * Creates a pre-verified account in {@link UserStatus#ACTIVE} state (e.g., admin-created teacher or staff).
     */
    public static User createActive(
            String rawPhone,
            String email,
            String passwordHash,
            String fullName,
            UserRole role,
            Instant verifiedAt) {
        Instant effectiveVerifiedAt = verifiedAt != null ? verifiedAt : Instant.now();
        return new User(rawPhone, email, passwordHash, fullName, role, UserStatus.ACTIVE, effectiveVerifiedAt);
    }

    /**
     * Attaches or replaces the 1:1 student profile. Restricted exclusively to {@link UserRole#STUDENT}.
     */
    public StudentProfile attachStudentProfile(GradeLevel gradeLevel, String governorate, String parentPhone) {
        if (this.status == UserStatus.DELETED) {
            throw new BusinessException(ErrorCode.ACCOUNT_STATE_INVALID, "Cannot attach profile to deleted user");
        }
        if (this.role != UserRole.STUDENT) {
            throw new BusinessException(ErrorCode.ACCOUNT_STATE_INVALID, "Student profile can only be linked to STUDENT role");
        }
        if (this.studentProfile == null) {
            this.studentProfile = new StudentProfile(this, gradeLevel, governorate, parentPhone);
        } else {
            this.studentProfile.updateAcademicDetails(gradeLevel, governorate, parentPhone);
        }
        return this.studentProfile;
    }

    /**
     * Transitions a PENDING (or SUSPENDED) account to ACTIVE upon verification.
     */
    public void activate(Instant verifiedAt) {
        if (this.status == UserStatus.DELETED) {
            throw new BusinessException(ErrorCode.ACCOUNT_STATE_INVALID, "Deleted accounts cannot be activated");
        }
        this.status = UserStatus.ACTIVE;
        if (this.phoneVerifiedAt == null) {
            this.phoneVerifiedAt = verifiedAt != null ? verifiedAt : Instant.now();
        }
        this.failedLoginCount = 0;
        this.lockedUntil = null;
    }

    /**
     * Suspends an account and revokes its active session.
     */
    public void suspend() {
        if (this.status == UserStatus.DELETED) {
            throw new BusinessException(ErrorCode.ACCOUNT_STATE_INVALID, "Deleted accounts cannot be suspended");
        }
        this.status = UserStatus.SUSPENDED;
        this.activeSessionId = null;
    }

    /**
     * Reactivates a previously SUSPENDED account.
     */
    public void reactivate() {
        if (this.status != UserStatus.SUSPENDED) {
            throw new BusinessException(ErrorCode.ACCOUNT_STATE_INVALID,
                    "Only SUSPENDED accounts can be reactivated; current status: " + this.status);
        }
        this.status = UserStatus.ACTIVE;
        this.failedLoginCount = 0;
        this.lockedUntil = null;
    }

    /**
     * Soft-disables the account and immediately erases/anonymizes PII per D-012 (Egyptian Law 151/2020)
     * while preserving historical foreign-key integrity and freeing the original phone number for reuse.
     */
    public void softDisableAndAnonymize() {
        if (this.status == UserStatus.DELETED) {
            return; // Idempotent
        }
        String uniqueSuffix = (getId() != null ? getId().toString() : UUID.randomUUID().toString())
                .replace("-", "")
                .substring(0, 16);
        this.status = UserStatus.DELETED;
        this.phone = "del_" + uniqueSuffix; // 20 chars exact, globally unique
        this.email = null;
        this.fullName = "Deleted User";
        this.passwordHash = "!DELETED!";
        this.phoneVerifiedAt = null;
        this.failedLoginCount = 0;
        this.lockedUntil = null;
        this.activeSessionId = null;
        this.avatarKey = null;
        this.studentProfile = null; // triggers orphanRemoval delete on student_profiles
    }

    public void updateAvatarKey(String newAvatarKey) {
        if (this.status == UserStatus.DELETED) {
            throw new BusinessException(ErrorCode.ACCOUNT_STATE_INVALID, "Cannot update avatar on deleted account");
        }
        if (this.role != UserRole.STUDENT
                && this.role != UserRole.TEACHER
                && this.role != UserRole.MODERATOR
                && this.role != UserRole.SUPPORT) {
            throw new BusinessException(
                    ErrorCode.ACCESS_DENIED,
                    "Profile avatar is only permitted for STUDENT, TEACHER, MODERATOR, and SUPPORT roles"
            );
        }
        if (newAvatarKey == null || newAvatarKey.isBlank()) {
            this.avatarKey = null;
            return;
        }
        String trimmed = newAvatarKey.trim();
        if (trimmed.length() > 300) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "avatarKey cannot exceed 300 characters");
        }
        this.avatarKey = trimmed;
    }

    public void updatePhone(String rawPhone) {
        if (this.status == UserStatus.DELETED) {
            throw new BusinessException(ErrorCode.ACCOUNT_STATE_INVALID, "Cannot update phone on deleted account");
        }
        this.phone = PhoneNormalizer.normalize(rawPhone);
    }

    public void updateEmail(String email) {
        if (this.status == UserStatus.DELETED) {
            throw new BusinessException(ErrorCode.ACCOUNT_STATE_INVALID, "Cannot update email on deleted account");
        }
        this.email = normalizeEmail(email);
    }

    public void updatePasswordHash(String newPasswordHash) {
        if (this.status == UserStatus.DELETED) {
            throw new BusinessException(ErrorCode.ACCOUNT_STATE_INVALID, "Cannot update password on deleted account");
        }
        this.passwordHash = requireNonBlank(newPasswordHash, "passwordHash");
    }

    /**
     * Completes an OTP-verified password recovery (ID-013): replaces password hash, terminates any active session,
     * and clears prior brute-force lockout counters so the verified account owner can immediately re-authenticate.
     */
    public void completePasswordReset(String newPasswordHash) {
        if (this.status != UserStatus.ACTIVE) {
            throw new BusinessException(
                    ErrorCode.ACCOUNT_STATE_INVALID,
                    "Password reset is only permitted for ACTIVE accounts"
            );
        }
        this.passwordHash = requireNonBlank(newPasswordHash, "passwordHash");
        this.activeSessionId = null;
        this.failedLoginCount = 0;
        this.lockedUntil = null;
    }

    public void recordFailedLogin(Instant now, int maxAttempts, Duration lockDuration) {
        if (this.status == UserStatus.DELETED) {
            return;
        }
        this.failedLoginCount++;
        if (this.failedLoginCount >= maxAttempts && lockDuration != null && !lockDuration.isZero() && !lockDuration.isNegative()) {
            Instant baseTime = now != null ? now : Instant.now();
            this.lockedUntil = baseTime.plus(lockDuration);
        }
    }

    public void recordSuccessfulLogin(UUID sessionId) {
        if (this.status != UserStatus.ACTIVE) {
            throw new BusinessException(ErrorCode.ACCOUNT_STATE_INVALID, "Only ACTIVE accounts can establish sessions");
        }
        this.failedLoginCount = 0;
        this.lockedUntil = null;
        this.activeSessionId = Objects.requireNonNull(sessionId, "sessionId must not be null");
    }

    public void clearActiveSession() {
        this.activeSessionId = null;
    }

    public void clearLockout() {
        this.failedLoginCount = 0;
        this.lockedUntil = null;
    }

    public boolean isActive() {
        return this.status == UserStatus.ACTIVE;
    }

    public boolean isDeleted() {
        return this.status == UserStatus.DELETED;
    }

    public boolean isLocked(Instant now) {
        Instant checkTime = now != null ? now : Instant.now();
        return this.lockedUntil != null && this.lockedUntil.isAfter(checkTime);
    }

    private static String normalizeEmail(String email) {
        if (email == null || email.isBlank()) {
            return null;
        }
        return email.trim().toLowerCase();
    }

    private static String requireNonBlank(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, fieldName + " must not be blank");
        }
        return value.trim();
    }
}
