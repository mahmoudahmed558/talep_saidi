package com.elsaidi.TalebSaidi.identity.application;

import com.elsaidi.TalebSaidi.common.audit.AuditTrailPublisher;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.security.CorrelationIdHolder;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.identity.api.AdminUserGovernanceView;
import com.elsaidi.TalebSaidi.identity.api.CreatePrivilegedUserRequest;
import com.elsaidi.TalebSaidi.identity.domain.PhoneNormalizer;
import com.elsaidi.TalebSaidi.identity.domain.User;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.identity.domain.UserStatus;
import com.elsaidi.TalebSaidi.identity.infrastructure.UserRepository;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Super Admin user governance service covering all platform roles (STUDENT, TEACHER, MODERATOR,
 * SUPPORT, SUPER_ADMIN), guarded privileged onboarding, last-SUPER_ADMIN protection, and full
 * before/after/actor/reason/correlationId audit logging (Wave 07 — ISS-01).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminUserGovernanceService {

    private final UserRepository userRepository;
    private final PasswordHashService passwordHashService;
    private final AuditTrailPublisher auditTrailPublisher;

    @Transactional(readOnly = true)
    public Page<AdminUserGovernanceView> searchUsers(
            UserRole role,
            UserStatus status,
            String query,
            int page,
            int size) {
        int boundedPage = Math.max(0, page);
        int boundedSize = Math.max(1, Math.min(size, 100));
        Pageable pageable = PageRequest.of(boundedPage, boundedSize, Sort.by(Sort.Direction.DESC, "createdAt"));

        Specification<User> spec = (root, cq, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (role != null) {
                predicates.add(cb.equal(root.get("role"), role));
            }
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            if (query != null && !query.isBlank()) {
                String trimmed = query.trim();
                String pattern = "%" + trimmed.toLowerCase(Locale.ROOT) + "%";
                List<Predicate> orPredicates = new ArrayList<>();
                orPredicates.add(cb.like(cb.lower(root.get("fullName")), pattern));
                orPredicates.add(cb.like(cb.lower(cb.coalesce(root.get("email"), "")), pattern));
                String digitsOnly = trimmed.replaceAll("[^0-9]", "");
                if (digitsOnly.length() >= 3) {
                    orPredicates.add(cb.like(root.get("phone"), "%" + digitsOnly + "%"));
                }
                predicates.add(cb.or(orPredicates.toArray(new Predicate[0])));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        Instant now = Instant.now();
        return userRepository.findAll(spec, pageable).map(u -> toMaskedView(u, now));
    }

    @Transactional
    public AdminUserGovernanceView createPrivilegedUser(
            CreatePrivilegedUserRequest request,
            AuthenticatedUser actor) {
        requireReason(request.reason());
        if (request.role() != UserRole.SUPPORT && request.role() != UserRole.SUPER_ADMIN) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED,
                    "Privileged admin provisioning supports only SUPPORT or SUPER_ADMIN roles");
        }
        if (!request.confirmElevatedCreation()) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED,
                    "Explicit elevated confirmation (confirmElevatedCreation=true) is required to create SUPPORT or SUPER_ADMIN accounts");
        }

        String normalizedPhone = PhoneNormalizer.normalize(request.phone());
        if (userRepository.existsByPhone(normalizedPhone)) {
            throw new BusinessException(ErrorCode.PHONE_ALREADY_REGISTERED);
        }
        String cleanEmail = (request.email() != null && !request.email().isBlank())
                ? request.email().trim().toLowerCase(Locale.ROOT)
                : null;
        if (cleanEmail != null && userRepository.existsByEmailIgnoreCase(cleanEmail)) {
            throw new BusinessException(ErrorCode.EMAIL_ALREADY_REGISTERED);
        }

        String passwordHash = passwordHashService.hash(request.password());
        Instant now = Instant.now();
        User created = User.createActive(
                normalizedPhone,
                cleanEmail,
                passwordHash,
                request.fullName().trim(),
                request.role(),
                now
        );
        User saved = userRepository.saveAndFlush(created);

        Map<String, Object> meta = baseAuditMeta(request.reason());
        meta.put("beforeStatus", "NONE");
        meta.put("afterStatus", saved.getStatus().name());
        meta.put("targetRole", saved.getRole().name());
        meta.put("maskedPhone", maskPhone(saved.getPhone()));
        auditTrailPublisher.publishAs(
                actor.userId(),
                actor.role(),
                "ADMIN_PRIVILEGED_USER_CREATED",
                "USER",
                saved.getId().toString(),
                meta
        );
        log.info("ADMIN_EVENT=PRIVILEGED_USER_CREATED actorId={} targetUserId={} role={}",
                actor.userId(), saved.getId(), saved.getRole());
        return toMaskedView(saved, now);
    }

    @Transactional
    public AdminUserGovernanceView suspendUser(UUID userId, String reason, AuthenticatedUser actor) {
        String cleanReason = requireReason(reason);
        User user = userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));

        if (user.getStatus() == UserStatus.DELETED) {
            throw new BusinessException(ErrorCode.ACCOUNT_STATE_INVALID, "Deleted accounts cannot be suspended");
        }
        if (user.getStatus() == UserStatus.SUSPENDED) {
            throw new BusinessException(ErrorCode.ACCOUNT_STATE_INVALID, "User account is already suspended");
        }

        // Non-negotiable safety invariant: NEVER suspend or deactivate the last active SUPER_ADMIN
        if (user.getRole() == UserRole.SUPER_ADMIN && user.getStatus() == UserStatus.ACTIVE) {
            long activeSuperAdmins = userRepository.countByRoleAndStatus(UserRole.SUPER_ADMIN, UserStatus.ACTIVE);
            if (activeSuperAdmins <= 1L) {
                throw new BusinessException(
                        ErrorCode.LAST_SUPER_ADMIN_PROTECTED,
                        "Cannot suspend the last active SUPER_ADMIN account on the platform"
                );
            }
        }

        UserStatus beforeStatus = user.getStatus();
        Instant now = Instant.now();
        user.suspend();
        User saved = userRepository.saveAndFlush(user);
        userRepository.revokeActiveRefreshTokens(saved.getId(), now);

        Map<String, Object> meta = baseAuditMeta(cleanReason);
        meta.put("targetRole", saved.getRole().name());
        meta.put("beforeStatus", beforeStatus.name());
        meta.put("afterStatus", saved.getStatus().name());
        auditTrailPublisher.publishAs(
                actor.userId(),
                actor.role(),
                "ADMIN_USER_SUSPENDED",
                "USER",
                saved.getId().toString(),
                meta
        );
        log.info("ADMIN_EVENT=USER_SUSPENDED actorId={} targetUserId={} role={} before={} after={}",
                actor.userId(), saved.getId(), saved.getRole(), beforeStatus, saved.getStatus());
        return toMaskedView(saved, now);
    }

    @Transactional
    public AdminUserGovernanceView activateUser(UUID userId, String reason, AuthenticatedUser actor) {
        String cleanReason = requireReason(reason);
        User user = userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));

        if (user.getStatus() == UserStatus.DELETED) {
            throw new BusinessException(ErrorCode.ACCOUNT_STATE_INVALID, "Deleted accounts cannot be reactivated");
        }
        if (user.getStatus() == UserStatus.ACTIVE) {
            throw new BusinessException(ErrorCode.ACCOUNT_STATE_INVALID, "User account is already active");
        }

        UserStatus beforeStatus = user.getStatus();
        Instant now = Instant.now();
        user.activate(now);
        User saved = userRepository.saveAndFlush(user);

        Map<String, Object> meta = baseAuditMeta(cleanReason);
        meta.put("targetRole", saved.getRole().name());
        meta.put("beforeStatus", beforeStatus.name());
        meta.put("afterStatus", saved.getStatus().name());
        auditTrailPublisher.publishAs(
                actor.userId(),
                actor.role(),
                "ADMIN_USER_ACTIVATED",
                "USER",
                saved.getId().toString(),
                meta
        );
        log.info("ADMIN_EVENT=USER_ACTIVATED actorId={} targetUserId={} role={} before={} after={}",
                actor.userId(), saved.getId(), saved.getRole(), beforeStatus, saved.getStatus());
        return toMaskedView(saved, now);
    }

    @Transactional
    public AdminUserGovernanceView unlockUser(UUID userId, String reason, AuthenticatedUser actor) {
        String cleanReason = requireReason(reason);
        User user = userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));

        Instant now = Instant.now();
        boolean wasLocked = user.isLocked(now);
        user.clearLockout();
        User saved = userRepository.saveAndFlush(user);

        Map<String, Object> meta = baseAuditMeta(cleanReason);
        meta.put("targetRole", saved.getRole().name());
        meta.put("beforeLocked", wasLocked);
        meta.put("afterLocked", false);
        auditTrailPublisher.publishAs(
                actor.userId(),
                actor.role(),
                "ADMIN_USER_UNLOCKED",
                "USER",
                saved.getId().toString(),
                meta
        );
        return toMaskedView(saved, now);
    }

    private static String requireReason(String reason) {
        if (reason == null || reason.trim().length() < 5) {
            throw new BusinessException(ErrorCode.ADMIN_REASON_REQUIRED);
        }
        return reason.trim();
    }

    private static Map<String, Object> baseAuditMeta(String reason) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("reason", reason);
        String cid = CorrelationIdHolder.get();
        if (cid != null && !cid.isBlank()) {
            meta.put("correlationId", cid);
        }
        return meta;
    }

    private static AdminUserGovernanceView toMaskedView(User u, Instant now) {
        return new AdminUserGovernanceView(
                u.getId(),
                u.getFullName(),
                maskPhone(u.getPhone()),
                maskEmail(u.getEmail()),
                u.getRole(),
                u.getStatus(),
                u.getActiveSessionId() != null,
                u.isLocked(now),
                u.getLockedUntil(),
                u.getFailedLoginCount(),
                u.getPhoneVerifiedAt(),
                u.getCreatedAt(),
                u.getUpdatedAt()
        );
    }

    public static String maskPhone(String phone) {
        if (phone == null || phone.isBlank()) {
            return null;
        }
        String trimmed = phone.trim();
        if (trimmed.length() <= 6) {
            return "****";
        }
        return trimmed.substring(0, 3) + "****" + trimmed.substring(trimmed.length() - 3);
    }

    public static String maskEmail(String email) {
        if (email == null || email.isBlank()) {
            return null;
        }
        int at = email.indexOf('@');
        if (at <= 1) {
            return "***";
        }
        return email.charAt(0) + "***" + email.substring(at);
    }
}
