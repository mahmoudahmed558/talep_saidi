package com.elsaidi.TalebSaidi.identity.domain;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UserDomainTest {

    @Test
    @DisplayName("ID-001: PhoneNormalizer converts Egyptian local, international, formatted, and Arabic digits to E.164")
    void phoneNormalizer_normalizesEgyptianAndArabicFormats() {
        assertThat(PhoneNormalizer.normalize("01012345678")).isEqualTo("+201012345678");
        assertThat(PhoneNormalizer.normalize(" 011-2345-6789 ")).isEqualTo("+201123456789");
        assertThat(PhoneNormalizer.normalize("00201212345678")).isEqualTo("+201212345678");
        assertThat(PhoneNormalizer.normalize("201512345678")).isEqualTo("+201512345678");
        assertThat(PhoneNormalizer.normalize("+201012345678")).isEqualTo("+201012345678");
        assertThat(PhoneNormalizer.normalize("٠١٠١٢٣٤٥٦٧٨")).isEqualTo("+201012345678");
    }

    @Test
    @DisplayName("ID-001: PhoneNormalizer rejects null, blank, or malformed numbers")
    void phoneNormalizer_rejectsBlankOrMalformed() {
        assertThatThrownBy(() -> PhoneNormalizer.normalize(null))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);

        assertThatThrownBy(() -> PhoneNormalizer.normalize("   "))
                .isInstanceOf(BusinessException.class);

        assertThatThrownBy(() -> PhoneNormalizer.normalize("12345"))
                .isInstanceOf(BusinessException.class);

        assertThatThrownBy(() -> PhoneNormalizer.normalize("not-a-phone"))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("ID-001: Full User account lifecycle PENDING -> ACTIVE -> SUSPENDED -> ACTIVE -> DELETED (PII wiped)")
    void userLifecycle_transitionsAndPiiAnonymization() {
        User student = User.createPending(
                "01012345678",
                "  Student.Ali@Example.COM ",
                "$2a$12$hash",
                "  Ali Mahmoud  ",
                UserRole.STUDENT
        );

        assertThat(student.getStatus()).isEqualTo(UserStatus.PENDING);
        assertThat(student.getPhone()).isEqualTo("+201012345678");
        assertThat(student.getEmail()).isEqualTo("student.ali@example.com");
        assertThat(student.getFullName()).isEqualTo("Ali Mahmoud");
        assertThat(student.getPhoneVerifiedAt()).isNull();
        assertThat(student.isActive()).isFalse();

        student.attachStudentProfile(GradeLevel.SEC_3, "  Assiut ", "01199998888");
        assertThat(student.getStudentProfile()).isNotNull();
        assertThat(student.getStudentProfile().getParentPhone()).isEqualTo("+201199998888");
        assertThat(student.getStudentProfile().getGovernorate()).isEqualTo("Assiut");

        Instant verifiedAt = Instant.parse("2026-11-19T12:00:00Z");
        student.activate(verifiedAt);
        assertThat(student.getStatus()).isEqualTo(UserStatus.ACTIVE);
        assertThat(student.getPhoneVerifiedAt()).isEqualTo(verifiedAt);
        assertThat(student.isActive()).isTrue();

        UUID sessionId = UUID.randomUUID();
        student.recordSuccessfulLogin(sessionId);
        assertThat(student.getActiveSessionId()).isEqualTo(sessionId);

        student.suspend();
        assertThat(student.getStatus()).isEqualTo(UserStatus.SUSPENDED);
        assertThat(student.getActiveSessionId()).isNull();
        assertThat(student.isActive()).isFalse();

        student.reactivate();
        assertThat(student.getStatus()).isEqualTo(UserStatus.ACTIVE);

        student.softDisableAndAnonymize();
        assertThat(student.isDeleted()).isTrue();
        assertThat(student.getStatus()).isEqualTo(UserStatus.DELETED);
        assertThat(student.getEmail()).isNull();
        assertThat(student.getFullName()).isEqualTo("Deleted User");
        assertThat(student.getPhone()).startsWith("del_").hasSizeLessThanOrEqualTo(20);
        assertThat(student.getPasswordHash()).isEqualTo("!DELETED!");
        assertThat(student.getStudentProfile()).isNull();
        assertThat(student.getActiveSessionId()).isNull();

        // Idempotent second call
        String anonymizedPhone = student.getPhone();
        student.softDisableAndAnonymize();
        assertThat(student.getPhone()).isEqualTo(anonymizedPhone);

        // Mutations after deletion must fail
        assertThatThrownBy(() -> student.activate(Instant.now()))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.ACCOUNT_STATE_INVALID);
        assertThatThrownBy(student::suspend)
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.ACCOUNT_STATE_INVALID);
        assertThatThrownBy(student::reactivate)
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.ACCOUNT_STATE_INVALID);
        assertThatThrownBy(() -> student.attachStudentProfile(GradeLevel.SEC_1, "Sohag", null))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.ACCOUNT_STATE_INVALID);
    }

    @Test
    @DisplayName("ID-001: Only SUSPENDED accounts can be reactivated; PENDING accounts require activate()")
    void userLifecycle_reactivateRejectsPendingAccount() {
        User pending = User.createPending("01012345678", null, "hash", "Test User", UserRole.STUDENT);
        assertThatThrownBy(pending::reactivate)
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.ACCOUNT_STATE_INVALID);
    }

    @Test
    @DisplayName("ID-001: StudentProfile attachment is strictly forbidden for non-STUDENT roles")
    void studentProfile_restrictedToStudentRole() {
        User teacher = User.createActive("01022223333", null, "hash", "Teacher", UserRole.TEACHER, Instant.now());
        assertThatThrownBy(() -> teacher.attachStudentProfile(GradeLevel.SEC_3, "Qena", null))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.ACCOUNT_STATE_INVALID);
    }

    @Test
    @DisplayName("ID-001: Failed login counter locks account temporarily and resets on success")
    void failedLoginAndLockoutTracking() {
        User user = User.createActive("01055556666", null, "hash", "Student", UserRole.STUDENT, Instant.now());
        Instant t0 = Instant.parse("2026-11-19T12:00:00Z");

        user.recordFailedLogin(t0, 3, Duration.ofMinutes(15));
        user.recordFailedLogin(t0.plusSeconds(10), 3, Duration.ofMinutes(15));
        assertThat(user.getFailedLoginCount()).isEqualTo(2);
        assertThat(user.isLocked(t0.plusSeconds(20))).isFalse();

        user.recordFailedLogin(t0.plusSeconds(30), 3, Duration.ofMinutes(15));
        assertThat(user.getFailedLoginCount()).isEqualTo(3);
        assertThat(user.isLocked(t0.plusSeconds(40))).isTrue();
        assertThat(user.isLocked(t0.plus(Duration.ofMinutes(20)))).isFalse();

        user.recordSuccessfulLogin(UUID.randomUUID());
        assertThat(user.getFailedLoginCount()).isZero();
        assertThat(user.getLockedUntil()).isNull();
    }

    @Test
    @DisplayName("ID-013: completePasswordReset replaces hash, clears active session and lockout, and rejects non-ACTIVE accounts")
    void completePasswordReset_enforcesActiveStatusAndClearsSessionAndLockout() {
        User active = User.createActive("01066667777", null, "$2a$12$oldHash", "Student", UserRole.STUDENT, Instant.now());
        active.recordSuccessfulLogin(UUID.randomUUID());
        active.recordFailedLogin(Instant.now(), 1, Duration.ofMinutes(15));
        assertThat(active.getActiveSessionId()).isNotNull();
        assertThat(active.getLockedUntil()).isNotNull();

        active.completePasswordReset("$2a$12$newHash");
        assertThat(active.getPasswordHash()).isEqualTo("$2a$12$newHash");
        assertThat(active.getActiveSessionId()).isNull();
        assertThat(active.getFailedLoginCount()).isZero();
        assertThat(active.getLockedUntil()).isNull();

        User pending = User.createPending("01066668888", null, "$2a$12$oldHash", "Pending", UserRole.STUDENT);
        assertThatThrownBy(() -> pending.completePasswordReset("$2a$12$newHash"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.ACCOUNT_STATE_INVALID);

        active.suspend();
        assertThatThrownBy(() -> active.completePasswordReset("$2a$12$anotherHash"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.ACCOUNT_STATE_INVALID);
    }
}
