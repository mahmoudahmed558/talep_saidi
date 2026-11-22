package com.elsaidi.TalebSaidi.enrollment.application;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.enrollment.domain.Enrollment;
import com.elsaidi.TalebSaidi.enrollment.domain.EnrollmentSource;
import com.elsaidi.TalebSaidi.enrollment.infrastructure.EnrollmentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("EnrollmentAccessPolicy Unit Tests (ENR-001, CAT-007)")
class EnrollmentAccessPolicyTest {

    @Mock
    private EnrollmentRepository enrollmentRepository;

    private EnrollmentAccessPolicy accessPolicy;

    private final UUID studentId = UUID.randomUUID();
    private final UUID courseId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        accessPolicy = new EnrollmentAccessPolicy(enrollmentRepository);
    }

    @Nested
    @DisplayName("evaluateAccess & canAccessCourse Tests")
    class EvaluateAccessTests {

        @Test
        @DisplayName("Returns NOT_ENROLLED when studentId or courseId is null")
        void nullInputsReturnNotEnrolled() {
            assertThat(accessPolicy.evaluateAccess(null, courseId)).isEqualTo(EnrollmentAccessDecision.NOT_ENROLLED);
            assertThat(accessPolicy.evaluateAccess(studentId, null)).isEqualTo(EnrollmentAccessDecision.NOT_ENROLLED);
            assertThat(accessPolicy.canAccessCourse(null, courseId)).isFalse();
        }

        @Test
        @DisplayName("Returns NOT_ENROLLED when no enrollment record exists in DB")
        void missingRecordReturnsNotEnrolled() {
            when(enrollmentRepository.findByStudentIdAndCourseId(studentId, courseId))
                    .thenReturn(Optional.empty());

            assertThat(accessPolicy.evaluateAccess(studentId, courseId)).isEqualTo(EnrollmentAccessDecision.NOT_ENROLLED);
            assertThat(accessPolicy.canAccessCourse(studentId, courseId)).isFalse();
        }

        @Test
        @DisplayName("Returns SUSPENDED when enrollment status is SUSPENDED")
        void suspendedEnrollmentReturnsSuspended() {
            Enrollment enrollment = Enrollment.createOpenEnded(studentId, courseId, EnrollmentSource.CODE);
            enrollment.suspend();

            when(enrollmentRepository.findByStudentIdAndCourseId(studentId, courseId))
                    .thenReturn(Optional.of(enrollment));

            assertThat(accessPolicy.evaluateAccess(studentId, courseId)).isEqualTo(EnrollmentAccessDecision.SUSPENDED);
            assertThat(accessPolicy.canAccessCourse(studentId, courseId)).isFalse();
        }

        @Test
        @DisplayName("Returns NOT_STARTED_YET when startsAt is in the future")
        void futureEnrollmentReturnsNotStarted() {
            Instant startsAt = Instant.now().plus(5, ChronoUnit.DAYS);
            Enrollment enrollment = Enrollment.create(studentId, courseId, EnrollmentSource.CODE, startsAt, null);

            when(enrollmentRepository.findByStudentIdAndCourseId(studentId, courseId))
                    .thenReturn(Optional.of(enrollment));

            assertThat(accessPolicy.evaluateAccess(studentId, courseId)).isEqualTo(EnrollmentAccessDecision.NOT_STARTED_YET);
            assertThat(accessPolicy.canAccessCourse(studentId, courseId)).isFalse();
        }

        @Test
        @DisplayName("Returns EXPIRED when expiresAt has passed or explicitly marked EXPIRED")
        void expiredEnrollmentReturnsExpired() {
            Instant startsAt = Instant.now().minus(30, ChronoUnit.DAYS);
            Instant expiresAt = Instant.now().minus(2, ChronoUnit.DAYS);
            Enrollment enrollment = Enrollment.create(studentId, courseId, EnrollmentSource.MANUAL, startsAt, expiresAt);

            when(enrollmentRepository.findByStudentIdAndCourseId(studentId, courseId))
                    .thenReturn(Optional.of(enrollment));

            assertThat(accessPolicy.evaluateAccess(studentId, courseId)).isEqualTo(EnrollmentAccessDecision.EXPIRED);
            assertThat(accessPolicy.canAccessCourse(studentId, courseId)).isFalse();
        }

        @Test
        @DisplayName("Returns GRANTED when enrollment is active within valid date window")
        void activeEnrollmentReturnsGranted() {
            Enrollment enrollment = Enrollment.createOpenEnded(studentId, courseId, EnrollmentSource.CODE);

            when(enrollmentRepository.findByStudentIdAndCourseId(studentId, courseId))
                    .thenReturn(Optional.of(enrollment));

            assertThat(accessPolicy.evaluateAccess(studentId, courseId)).isEqualTo(EnrollmentAccessDecision.GRANTED);
            assertThat(accessPolicy.canAccessCourse(studentId, courseId)).isTrue();
        }
    }

    @Nested
    @DisplayName("assertCanAccessCourse Fail-Closed Assertions")
    class AssertAccessTests {

        @Test
        @DisplayName("assertCanAccessCourse: succeeds without exception when GRANTED")
        void assertSucceedsWhenGranted() {
            Enrollment enrollment = Enrollment.createOpenEnded(studentId, courseId, EnrollmentSource.CODE);
            when(enrollmentRepository.findByStudentIdAndCourseId(studentId, courseId))
                    .thenReturn(Optional.of(enrollment));

            assertThatCode(() -> accessPolicy.assertCanAccessCourse(studentId, courseId))
                    .doesNotThrowAnyException();
        }

        @Test
        @DisplayName("assertCanAccessCourse: throws 403 BIZ-004 ENROLLMENT_REQUIRED when NOT_ENROLLED")
        void assertThrowsWhenNotEnrolled() {
            when(enrollmentRepository.findByStudentIdAndCourseId(studentId, courseId))
                    .thenReturn(Optional.empty());

            assertThatThrownBy(() -> accessPolicy.assertCanAccessCourse(studentId, courseId))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(ex -> {
                        BusinessException be = (BusinessException) ex;
                        assertThat(be.getErrorCode()).isEqualTo(ErrorCode.ENROLLMENT_REQUIRED);
                    });
        }

        @Test
        @DisplayName("assertCanAccessCourse: throws 403 BIZ-004 ENROLLMENT_REQUIRED when SUSPENDED")
        void assertThrowsWhenSuspended() {
            Enrollment enrollment = Enrollment.createOpenEnded(studentId, courseId, EnrollmentSource.CODE);
            enrollment.suspend();
            when(enrollmentRepository.findByStudentIdAndCourseId(studentId, courseId))
                    .thenReturn(Optional.of(enrollment));

            assertThatThrownBy(() -> accessPolicy.assertCanAccessCourse(studentId, courseId))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(ex -> {
                        BusinessException be = (BusinessException) ex;
                        assertThat(be.getErrorCode()).isEqualTo(ErrorCode.ENROLLMENT_REQUIRED);
                    });
        }

        @Test
        @DisplayName("assertCanAccessCourse: throws 403 BIZ-004 ENROLLMENT_REQUIRED when EXPIRED")
        void assertThrowsWhenExpired() {
            Instant startsAt = Instant.now().minus(20, ChronoUnit.DAYS);
            Instant expiresAt = Instant.now().minus(1, ChronoUnit.DAYS);
            Enrollment enrollment = Enrollment.create(studentId, courseId, EnrollmentSource.CODE, startsAt, expiresAt);
            when(enrollmentRepository.findByStudentIdAndCourseId(studentId, courseId))
                    .thenReturn(Optional.of(enrollment));

            assertThatThrownBy(() -> accessPolicy.assertCanAccessCourse(studentId, courseId))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(ex -> {
                        BusinessException be = (BusinessException) ex;
                        assertThat(be.getErrorCode()).isEqualTo(ErrorCode.ENROLLMENT_REQUIRED);
                    });
        }

        @Test
        @DisplayName("evaluateAccess & assertCanAccessCourse: returns REVOKED and throws 403 BIZ-004 when REVOKED (ENR-005)")
        void assertThrowsWhenRevoked() {
            Enrollment enrollment = Enrollment.createOpenEnded(studentId, courseId, EnrollmentSource.CODE);
            enrollment.revoke("سحب الاشتراك بسبب مخالفة", UUID.randomUUID(), Instant.now());
            when(enrollmentRepository.findByStudentIdAndCourseId(studentId, courseId))
                    .thenReturn(Optional.of(enrollment));

            assertThat(accessPolicy.evaluateAccess(studentId, courseId)).isEqualTo(EnrollmentAccessDecision.REVOKED);
            assertThat(accessPolicy.canAccessCourse(studentId, courseId)).isFalse();
            assertThatThrownBy(() -> accessPolicy.assertCanAccessCourse(studentId, courseId))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(ex -> {
                        BusinessException be = (BusinessException) ex;
                        assertThat(be.getErrorCode()).isEqualTo(ErrorCode.ENROLLMENT_REQUIRED);
                    });
        }
    }
}
