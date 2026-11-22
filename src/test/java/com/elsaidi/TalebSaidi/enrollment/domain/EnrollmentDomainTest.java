package com.elsaidi.TalebSaidi.enrollment.domain;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Enrollment Domain Model & Lifecycle Unit Tests (ENR-001)")
class EnrollmentDomainTest {

    private final UUID studentId = UUID.randomUUID();
    private final UUID courseId = UUID.randomUUID();

    @Nested
    @DisplayName("Creation & Invariant Validation")
    class CreationTests {

        @Test
        @DisplayName("createOpenEnded: creates ACTIVE enrollment starting now without expiration")
        void createsActiveOpenEndedEnrollment() {
            Enrollment enrollment = Enrollment.createOpenEnded(studentId, courseId, EnrollmentSource.CODE);

            assertThat(enrollment.getStudentId()).isEqualTo(studentId);
            assertThat(enrollment.getCourseId()).isEqualTo(courseId);
            assertThat(enrollment.getSource()).isEqualTo(EnrollmentSource.CODE);
            assertThat(enrollment.getStatus()).isEqualTo(EnrollmentStatus.ACTIVE);
            assertThat(enrollment.getStartsAt()).isNotNull();
            assertThat(enrollment.getExpiresAt()).isNull();
            assertThat(enrollment.isActive(Instant.now())).isTrue();
            assertThat(enrollment.isExpired(Instant.now())).isFalse();
            assertThat(enrollment.isSuspended()).isFalse();
        }

        @Test
        @DisplayName("create: creates time-bounded ACTIVE enrollment")
        void createsTimeBoundedEnrollment() {
            Instant startsAt = Instant.now().minus(1, ChronoUnit.DAYS);
            Instant expiresAt = Instant.now().plus(30, ChronoUnit.DAYS);

            Enrollment enrollment = Enrollment.create(studentId, courseId, EnrollmentSource.MANUAL, startsAt, expiresAt);

            assertThat(enrollment.getSource()).isEqualTo(EnrollmentSource.MANUAL);
            assertThat(enrollment.getStatus()).isEqualTo(EnrollmentStatus.ACTIVE);
            assertThat(enrollment.getStartsAt()).isEqualTo(startsAt);
            assertThat(enrollment.getExpiresAt()).isEqualTo(expiresAt);
            assertThat(enrollment.isActive(Instant.now())).isTrue();
        }

        @Test
        @DisplayName("Rejects creation when expiresAt is before startsAt")
        void rejectsExpiresBeforeStarts() {
            Instant startsAt = Instant.now();
            Instant expiresAt = startsAt.minus(1, ChronoUnit.HOURS);

            assertThatThrownBy(() -> Enrollment.create(studentId, courseId, EnrollmentSource.PAYMENT, startsAt, expiresAt))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(ex -> {
                        BusinessException be = (BusinessException) ex;
                        assertThat(be.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_FAILED);
                    });
        }

        @Test
        @DisplayName("Rejects null mandatory parameters")
        void rejectsNullMandatoryFields() {
            assertThatThrownBy(() -> Enrollment.create(null, courseId, EnrollmentSource.CODE, Instant.now(), null))
                    .isInstanceOf(NullPointerException.class);

            assertThatThrownBy(() -> Enrollment.create(studentId, null, EnrollmentSource.CODE, Instant.now(), null))
                    .isInstanceOf(NullPointerException.class);

            assertThatThrownBy(() -> Enrollment.create(studentId, courseId, null, Instant.now(), null))
                    .isInstanceOf(NullPointerException.class);
        }
    }

    @Nested
    @DisplayName("Active Date Window & Expiry Checks")
    class DateWindowTests {

        @Test
        @DisplayName("isActive: returns false before startsAt")
        void notActiveBeforeStart() {
            Instant startsAt = Instant.now().plus(2, ChronoUnit.DAYS);
            Instant expiresAt = startsAt.plus(30, ChronoUnit.DAYS);

            Enrollment enrollment = Enrollment.create(studentId, courseId, EnrollmentSource.CODE, startsAt, expiresAt);

            assertThat(enrollment.hasStarted(Instant.now())).isFalse();
            assertThat(enrollment.isActive(Instant.now())).isFalse();
            assertThat(enrollment.isExpired(Instant.now())).isFalse();
        }

        @Test
        @DisplayName("isActive: returns false after expiresAt; isExpired returns true")
        void notActiveAfterExpiry() {
            Instant startsAt = Instant.now().minus(30, ChronoUnit.DAYS);
            Instant expiresAt = Instant.now().minus(1, ChronoUnit.DAYS);

            Enrollment enrollment = Enrollment.create(studentId, courseId, EnrollmentSource.CODE, startsAt, expiresAt);

            assertThat(enrollment.hasStarted(Instant.now())).isTrue();
            assertThat(enrollment.isActive(Instant.now())).isFalse();
            assertThat(enrollment.isExpired(Instant.now())).isTrue();
        }
    }

    @Nested
    @DisplayName("State Transitions (BR-13)")
    class StateTransitionTests {

        @Test
        @DisplayName("suspend & reactivate: suspends active enrollment and reactivates it")
        void suspendAndReactivate() {
            Enrollment enrollment = Enrollment.createOpenEnded(studentId, courseId, EnrollmentSource.CODE);
            assertThat(enrollment.isActive(Instant.now())).isTrue();

            enrollment.suspend();
            assertThat(enrollment.getStatus()).isEqualTo(EnrollmentStatus.SUSPENDED);
            assertThat(enrollment.isSuspended()).isTrue();
            assertThat(enrollment.isActive(Instant.now())).isFalse();

            enrollment.reactivate();
            assertThat(enrollment.getStatus()).isEqualTo(EnrollmentStatus.ACTIVE);
            assertThat(enrollment.isSuspended()).isFalse();
            assertThat(enrollment.isActive(Instant.now())).isTrue();
        }

        @Test
        @DisplayName("expire: explicitly marks enrollment as EXPIRED")
        void explicitExpiry() {
            Enrollment enrollment = Enrollment.createOpenEnded(studentId, courseId, EnrollmentSource.CODE);
            enrollment.expire();

            assertThat(enrollment.getStatus()).isEqualTo(EnrollmentStatus.EXPIRED);
            assertThat(enrollment.isExpired(Instant.now())).isTrue();
            assertThat(enrollment.isActive(Instant.now())).isFalse();
        }

        @Test
        @DisplayName("updateExpiration: extends validity and revives EXPIRED enrollment if new date is in future")
        void updateExpirationExtendsAndReactivates() {
            Instant startsAt = Instant.now().minus(10, ChronoUnit.DAYS);
            Instant expiresAt = Instant.now().minus(2, ChronoUnit.DAYS);

            Enrollment enrollment = Enrollment.create(studentId, courseId, EnrollmentSource.CODE, startsAt, expiresAt);
            enrollment.expire();
            assertThat(enrollment.isExpired(Instant.now())).isTrue();

            Instant newExpiresAt = Instant.now().plus(20, ChronoUnit.DAYS);
            enrollment.updateExpiration(newExpiresAt);

            assertThat(enrollment.getExpiresAt()).isEqualTo(newExpiresAt);
            assertThat(enrollment.getStatus()).isEqualTo(EnrollmentStatus.ACTIVE);
            assertThat(enrollment.isActive(Instant.now())).isTrue();
        }

        @Test
        @DisplayName("updateExpiration: rejects new expiration before startsAt")
        void rejectsInvalidNewExpiration() {
            Instant startsAt = Instant.now();
            Enrollment enrollment = Enrollment.createOpenEnded(studentId, courseId, EnrollmentSource.CODE);

            assertThatThrownBy(() -> enrollment.updateExpiration(startsAt.minus(1, ChronoUnit.DAYS)))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode()).isEqualTo(ErrorCode.VALIDATION_FAILED));
        }

        @Test
        @DisplayName("revoke: sets REVOKED with reason, blocks reactivate/suspend/updateExpiration, and allows explicit regrantManual (ENR-005)")
        void revokeLifecycleAndExplicitRegrant() {
            UUID actorId = UUID.randomUUID();
            Instant now = Instant.now();
            Enrollment enrollment = Enrollment.createOpenEnded(studentId, courseId, EnrollmentSource.CODE);

            // Blank or too-short reason rejected
            assertThatThrownBy(() -> enrollment.revoke("  ", actorId, now))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode()).isEqualTo(ErrorCode.VALIDATION_FAILED));
            assertThatThrownBy(() -> enrollment.revoke("ab", actorId, now))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode()).isEqualTo(ErrorCode.VALIDATION_FAILED));

            // Valid revoke succeeds
            enrollment.revoke("مشاركة الحساب بالمخالفة للشروط", actorId, now);
            assertThat(enrollment.getStatus()).isEqualTo(EnrollmentStatus.REVOKED);
            assertThat(enrollment.isRevoked()).isTrue();
            assertThat(enrollment.isActive(now)).isFalse();
            assertThat(enrollment.getStatusReason()).isEqualTo("مشاركة الحساب بالمخالفة للشروط");
            assertThat(enrollment.getStatusChangedBy()).isEqualTo(actorId);
            assertThat(enrollment.getStatusChangedAt()).isEqualTo(now);

            // Cannot reactivate, suspend, or update expiration on REVOKED enrollment
            assertThatThrownBy(() -> enrollment.reactivate("محاولة إعادة", actorId, now))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode()).isEqualTo(ErrorCode.ENROLLMENT_STATE_INVALID));
            assertThatThrownBy(() -> enrollment.suspend("محاولة تعليق", actorId, now))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode()).isEqualTo(ErrorCode.ENROLLMENT_STATE_INVALID));
            assertThatThrownBy(() -> enrollment.updateExpiration(now.plus(30, ChronoUnit.DAYS), "تمديد", actorId, now))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode()).isEqualTo(ErrorCode.ENROLLMENT_STATE_INVALID));

            // Explicit manual re-grant succeeds and updates source/reason
            enrollment.regrantManual(now, now.plus(30, ChronoUnit.DAYS), "تمت تسوية المخالفة وإعادة المنح", actorId, now);
            assertThat(enrollment.getStatus()).isEqualTo(EnrollmentStatus.ACTIVE);
            assertThat(enrollment.getSource()).isEqualTo(EnrollmentSource.MANUAL);
            assertThat(enrollment.isActive(now)).isTrue();
            assertThat(enrollment.getStatusReason()).isEqualTo("تمت تسوية المخالفة وإعادة المنح");
        }
    }
}
