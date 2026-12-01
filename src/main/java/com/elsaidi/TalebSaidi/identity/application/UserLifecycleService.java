package com.elsaidi.TalebSaidi.identity.application;

import com.elsaidi.TalebSaidi.common.audit.AuditTrailPublisher;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.identity.api.UserAccountView;
import com.elsaidi.TalebSaidi.identity.api.UserSummaryView;
import com.elsaidi.TalebSaidi.identity.domain.GradeLevel;
import com.elsaidi.TalebSaidi.identity.domain.PhoneNormalizer;
import com.elsaidi.TalebSaidi.identity.domain.User;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.identity.domain.UserStatus;
import com.elsaidi.TalebSaidi.identity.infrastructure.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Application service orchestrating account creation, student profile linking,
 * lifecycle transitions (activate/suspend/reactivate/soft-disable), and retrieval.
 */
@Service
@RequiredArgsConstructor
public class UserLifecycleService {

    private final UserRepository userRepository;
    private final ActiveSessionStore activeSessionStore;
    private final AuditTrailPublisher auditTrailPublisher;
    private final com.elsaidi.TalebSaidi.media.application.MediaImageStorageService mediaImageStorageService;

    @Transactional
    public UserAccountView createPendingAccount(
            String rawPhone,
            String email,
            String passwordHash,
            String fullName,
            UserRole role) {
        String normalizedPhone = PhoneNormalizer.normalize(rawPhone);
        ensureUniqueIdentifiers(normalizedPhone, email);

        User user = User.createPending(normalizedPhone, email, passwordHash, fullName, role);
        User saved = userRepository.saveAndFlush(user);
        return toView(saved);
    }

    @Transactional
    public UserAccountView createAccount(
            String rawPhone,
            String email,
            String passwordHash,
            String fullName,
            UserRole role,
            boolean activeImmediately) {
        String normalizedPhone = PhoneNormalizer.normalize(rawPhone);
        ensureUniqueIdentifiers(normalizedPhone, email);

        User user = activeImmediately
                ? User.createActive(normalizedPhone, email, passwordHash, fullName, role, Instant.now())
                : User.createPending(normalizedPhone, email, passwordHash, fullName, role);

        User saved = userRepository.saveAndFlush(user);
        return toView(saved);
    }

    @Transactional
    public UserAccountView createStudentAccount(
            String rawPhone,
            String email,
            String passwordHash,
            String fullName,
            GradeLevel gradeLevel,
            String governorate,
            String parentPhone,
            boolean activeImmediately) {
        String normalizedPhone = PhoneNormalizer.normalize(rawPhone);
        ensureUniqueIdentifiers(normalizedPhone, email);

        User user = activeImmediately
                ? User.createActive(normalizedPhone, email, passwordHash, fullName, UserRole.STUDENT, Instant.now())
                : User.createPending(normalizedPhone, email, passwordHash, fullName, UserRole.STUDENT);

        user.attachStudentProfile(gradeLevel, governorate, parentPhone);
        User saved = userRepository.saveAndFlush(user);
        return toView(saved);
    }

    @Transactional(readOnly = true)
    public UserAccountView getById(UUID userId) {
        User user = userRepository.findWithProfileById(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
        return toView(user);
    }

    @Transactional(readOnly = true)
    public UserAccountView getByPhone(String rawPhone) {
        String normalizedPhone = PhoneNormalizer.normalize(rawPhone);
        User user = userRepository.findWithProfileByPhone(normalizedPhone)
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
        return toView(user);
    }

    @Transactional(readOnly = true)
    public Map<UUID, UserSummaryView> getSummariesByIds(Collection<UUID> userIds) {
        if (userIds == null || userIds.isEmpty()) {
            return Collections.emptyMap();
        }
        return userRepository.findAllByIdIn(userIds).stream()
                .map(u -> new UserSummaryView(
                        u.getId(),
                        u.getFullName(),
                        PhoneNormalizer.maskSafe(u.getPhone()),
                        u.getRole(),
                        u.getStatus(),
                        u.getAvatarKey()))
                .collect(Collectors.toMap(UserSummaryView::id, Function.identity()));
    }

    /**
     * Scoped search within a caller-provided set of user IDs (e.g., students enrolled in a teacher's space)
     * matching by Arabic/English full name or Egyptian phone number (full or partial digits).
     * Always returns masked phone numbers (ENR-005).
     */
    @Transactional(readOnly = true)
    public Map<UUID, UserSummaryView> searchSummariesByIdsAndQuery(Collection<UUID> userIds, String rawQuery) {
        if (userIds == null || userIds.isEmpty()) {
            return Collections.emptyMap();
        }
        if (rawQuery == null || rawQuery.isBlank()) {
            return getSummariesByIds(userIds);
        }
        String term = rawQuery.trim();
        String namePattern = "%" + term.toLowerCase(java.util.Locale.ROOT) + "%";
        String normalizedPhone = "";
        boolean matchExactPhone = false;
        try {
            normalizedPhone = PhoneNormalizer.normalize(term);
            matchExactPhone = true;
        } catch (RuntimeException ignored) {
            // Partial digits or non-phone name query
        }
        String digitsOnly = term.replaceAll("\\D", "");
        boolean matchDigits = digitsOnly.length() >= 3;
        String digitsPattern = matchDigits ? "%" + digitsOnly + "%" : "__NO_MATCH__";

        return userRepository.searchUsersByIdsAndTerm(
                        userIds, namePattern, matchExactPhone, normalizedPhone, matchDigits, digitsPattern).stream()
                .map(u -> new UserSummaryView(
                        u.getId(),
                        u.getFullName(),
                        PhoneNormalizer.maskSafe(u.getPhone()),
                        u.getRole(),
                        u.getStatus()))
                .collect(Collectors.toMap(UserSummaryView::id, Function.identity()));
    }

    @Transactional
    public UserAccountView activateAccount(UUID userId, Instant verifiedAt) {
        User user = findUserOrThrow(userId);
        user.activate(verifiedAt);
        User saved = userRepository.saveAndFlush(user);
        return toView(saved);
    }

    @Transactional
    public UserAccountView suspendAccount(UUID userId) {
        User user = findUserOrThrow(userId);
        UserStatus prev = user.getStatus();
        user.suspend();
        User saved = userRepository.saveAndFlush(user);
        userRepository.revokeActiveRefreshTokens(userId, Instant.now());
        activeSessionStore.evictSession(userId);
        auditTrailPublisher.publish(
                "USER_SUSPENDED",
                "USER",
                userId.toString(),
                Map.of(
                        "phone", PhoneNormalizer.maskSafe(user.getPhone()),
                        "previousStatus", prev.name(),
                        "newStatus", saved.getStatus().name()
                )
        );
        return toView(saved);
    }

    @Transactional
    public UserAccountView reactivateAccount(UUID userId) {
        User user = findUserOrThrow(userId);
        UserStatus prev = user.getStatus();
        user.reactivate();
        User saved = userRepository.saveAndFlush(user);
        auditTrailPublisher.publish(
                "USER_REACTIVATED",
                "USER",
                userId.toString(),
                Map.of(
                        "phone", PhoneNormalizer.maskSafe(user.getPhone()),
                        "previousStatus", prev.name(),
                        "newStatus", saved.getStatus().name()
                )
        );
        return toView(saved);
    }

    @Transactional
    public UserAccountView softDisableAccount(UUID userId) {
        User user = findUserOrThrow(userId);
        UserStatus prev = user.getStatus();
        user.softDisableAndAnonymize();
        User saved = userRepository.saveAndFlush(user);
        userRepository.revokeActiveRefreshTokens(userId, Instant.now());
        activeSessionStore.evictSession(userId);
        auditTrailPublisher.publish(
                "USER_DELETED_ANONYMIZED",
                "USER",
                userId.toString(),
                Map.of(
                        "previousStatus", prev.name(),
                        "newStatus", saved.getStatus().name()
                )
        );
        return toView(saved);
    }

    /**
     * Uploads and replaces the authenticated user's profile avatar (Wave 04 — ISS-08).
     * Allowed strictly for {@code STUDENT}, {@code TEACHER}, {@code MODERATOR}, and {@code SUPPORT};
     * {@code SUPER_ADMIN} is explicitly forbidden (403 SEC-002).
     */
    @Transactional
    public UserAccountView uploadOwnAvatar(UUID userId, byte[] rawBytes, String declaredContentType) {
        User user = findUserOrThrow(userId);
        if (user.getRole() != UserRole.STUDENT
                && user.getRole() != UserRole.TEACHER
                && user.getRole() != UserRole.MODERATOR
                && user.getRole() != UserRole.SUPPORT) {
            throw new BusinessException(
                    ErrorCode.ACCESS_DENIED,
                    "Avatar upload is strictly restricted to STUDENT, TEACHER, MODERATOR, and SUPPORT roles"
            );
        }
        String previousKey = user.getAvatarKey();
        com.elsaidi.TalebSaidi.media.application.MediaImageStorageService.StoredImageInfo stored =
                mediaImageStorageService.storePublicImage(
                        com.elsaidi.TalebSaidi.media.application.MediaImageStorageService.PublicImageCategory.AVATARS,
                        user.getId(),
                        rawBytes,
                        declaredContentType
                );
        user.updateAvatarKey(stored.storageKey());
        User saved = userRepository.saveAndFlush(user);
        if (previousKey != null && !previousKey.equals(stored.storageKey())) {
            mediaImageStorageService.deleteByKeyIfExists(previousKey);
        }
        auditTrailPublisher.publish(
                "USER_AVATAR_UPDATED",
                "USER",
                saved.getId().toString(),
                Map.of("role", saved.getRole().name(), "sizeBytes", stored.sizeBytes())
        );
        return toView(saved);
    }

    @Transactional
    public UserAccountView removeOwnAvatar(UUID userId) {
        User user = findUserOrThrow(userId);
        if (user.getRole() != UserRole.STUDENT
                && user.getRole() != UserRole.TEACHER
                && user.getRole() != UserRole.MODERATOR
                && user.getRole() != UserRole.SUPPORT) {
            throw new BusinessException(
                    ErrorCode.ACCESS_DENIED,
                    "Avatar management is strictly restricted to STUDENT, TEACHER, MODERATOR, and SUPPORT roles"
            );
        }
        String previousKey = user.getAvatarKey();
        user.updateAvatarKey(null);
        User saved = userRepository.saveAndFlush(user);
        if (previousKey != null) {
            mediaImageStorageService.deleteByKeyIfExists(previousKey);
        }
        auditTrailPublisher.publish(
                "USER_AVATAR_REMOVED",
                "USER",
                saved.getId().toString(),
                Map.of("role", saved.getRole().name())
        );
        return toView(saved);
    }

    private User findUserOrThrow(UUID userId) {
        return userRepository.findWithProfileById(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
    }

    private void ensureUniqueIdentifiers(String normalizedPhone, String email) {
        if (userRepository.existsByPhone(normalizedPhone)) {
            throw new BusinessException(ErrorCode.PHONE_ALREADY_REGISTERED);
        }
        if (email != null && !email.isBlank() && userRepository.existsByEmailIgnoreCase(email.trim())) {
            throw new BusinessException(ErrorCode.EMAIL_ALREADY_REGISTERED);
        }
    }

    private static UserAccountView toView(User user) {
        UserAccountView.StudentProfileView profileView = null;
        if (user.getStudentProfile() != null) {
            profileView = new UserAccountView.StudentProfileView(
                    user.getStudentProfile().getGradeLevel(),
                    user.getStudentProfile().getGovernorate(),
                    user.getStudentProfile().getParentPhone()
            );
        }
        return new UserAccountView(
                user.getId(),
                user.getPhone(),
                user.getEmail(),
                user.getFullName(),
                user.getRole(),
                user.getStatus(),
                user.getPhoneVerifiedAt(),
                user.getCreatedAt(),
                user.getUpdatedAt(),
                profileView,
                user.getAvatarKey()
        );
    }
}
