package com.elsaidi.TalebSaidi.identity.application;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.identity.api.UserAccountView;
import com.elsaidi.TalebSaidi.identity.domain.GradeLevel;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.identity.domain.UserStatus;
import com.elsaidi.TalebSaidi.identity.infrastructure.StudentProfileRepository;
import com.elsaidi.TalebSaidi.identity.infrastructure.UserRepository;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@EnabledIf("isPostgres18Available")
class UserRepositoryIntegrationTest {

    private static Postgres18TestServer postgres;

    @Autowired
    private UserLifecycleService userLifecycleService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private StudentProfileRepository studentProfileRepository;

    static boolean isPostgres18Available() {
        return Postgres18TestServer.isAvailable();
    }

    @BeforeAll
    static void startPostgres() {
        postgres = Postgres18TestServer.start();
    }

    @AfterAll
    static void stopPostgres() {
        if (postgres != null) {
            postgres.close();
        }
    }

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        if (postgres != null) {
            registry.add("spring.datasource.url", postgres::getJdbcUrl);
            registry.add("spring.datasource.username", postgres::getUsername);
            registry.add("spring.datasource.password", postgres::getPassword);
        }
    }

    @Test
    @DisplayName("ID-001: Persist student account + StudentProfile, verify UUIDv7, timestamps, and normalized retrieval")
    void createAndRetrieveStudentAccountWithProfile() {
        UserAccountView created = userLifecycleService.createStudentAccount(
                "01012340001",
                "Student.One@Saidi.com",
                "$2a$12$encodedHashValue",
                "محمود أحمد الصعيدي",
                GradeLevel.SEC_3,
                "أسيوط",
                "01112340001",
                false
        );

        assertThat(created.id()).isNotNull();
        assertThat(created.id().version()).isEqualTo(7);
        assertThat(created.phone()).isEqualTo("+201012340001");
        assertThat(created.email()).isEqualTo("student.one@saidi.com");
        assertThat(created.role()).isEqualTo(UserRole.STUDENT);
        assertThat(created.status()).isEqualTo(UserStatus.PENDING);
        assertThat(created.createdAt()).isNotNull();
        assertThat(created.updatedAt()).isNotNull();
        assertThat(created.studentProfile()).isNotNull();
        assertThat(created.studentProfile().gradeLevel()).isEqualTo(GradeLevel.SEC_3);
        assertThat(created.studentProfile().governorate()).isEqualTo("أسيوط");
        assertThat(created.studentProfile().parentPhone()).isEqualTo("+201112340001");

        // Retrieval by raw unnormalized phone resolves identically
        UserAccountView fetchedByPhone = userLifecycleService.getByPhone("01012340001");
        assertThat(fetchedByPhone.id()).isEqualTo(created.id());
        assertThat(fetchedByPhone.studentProfile().governorate()).isEqualTo("أسيوط");
    }

    @Test
    @DisplayName("ID-001: Account lifecycle transitions update PostgreSQL state and softDelete wipes PII and StudentProfile (D-012)")
    void lifecycleTransitionsAndSoftDeleteWipesPii() {
        UserAccountView created = userLifecycleService.createStudentAccount(
                "01012340002",
                "wipe.me@saidi.com",
                "$2a$12$hash",
                "طالب للحذف",
                GradeLevel.SEC_2,
                "سوهاج",
                null,
                false
        );

        UserAccountView activated = userLifecycleService.activateAccount(created.id(), Instant.now());
        assertThat(activated.status()).isEqualTo(UserStatus.ACTIVE);
        assertThat(activated.phoneVerifiedAt()).isNotNull();

        UserAccountView suspended = userLifecycleService.suspendAccount(created.id());
        assertThat(suspended.status()).isEqualTo(UserStatus.SUSPENDED);

        UserAccountView reactivated = userLifecycleService.reactivateAccount(created.id());
        assertThat(reactivated.status()).isEqualTo(UserStatus.ACTIVE);

        assertThat(studentProfileRepository.existsById(created.id())).isTrue();

        UserAccountView deleted = userLifecycleService.softDisableAccount(created.id());
        assertThat(deleted.status()).isEqualTo(UserStatus.DELETED);
        assertThat(deleted.email()).isNull();
        assertThat(deleted.fullName()).isEqualTo("Deleted User");
        assertThat(deleted.phone()).startsWith("del_");
        assertThat(deleted.studentProfile()).isNull();

        // Verify student_profiles row is physically deleted in DB (D-012)
        assertThat(studentProfileRepository.existsById(created.id())).isFalse();

        // Verify original phone number is freed for fresh re-registration
        UserAccountView reregistered = userLifecycleService.createStudentAccount(
                "01012340002",
                null,
                "$2a$12$newhash",
                "طالب جديد بنفس الرقم",
                GradeLevel.SEC_1,
                "قنا",
                null,
                true
        );
        assertThat(reregistered.id()).isNotEqualTo(created.id());
        assertThat(reregistered.status()).isEqualTo(UserStatus.ACTIVE);
    }

    @Test
    @DisplayName("ID-001: Duplicate normalized phone or case-insensitive email are rejected")
    void duplicatePhoneOrEmailRejected() {
        userLifecycleService.createPendingAccount(
                "01012340003",
                "Unique.Teacher@Saidi.com",
                "$2a$12$hash",
                "أستاذ أول",
                UserRole.TEACHER
        );

        assertThatThrownBy(() -> userLifecycleService.createPendingAccount(
                "+201012340003", // Same normalized phone
                "other@saidi.com",
                "$2a$12$hash",
                "أستاذ مكرر",
                UserRole.TEACHER
        ))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.PHONE_ALREADY_REGISTERED);

        assertThatThrownBy(() -> userLifecycleService.createPendingAccount(
                "01012340004",
                "unique.teacher@saidi.com", // Case-insensitive duplicate email
                "$2a$12$hash",
                "أستاذ مكرر ايميل",
                UserRole.MODERATOR
        ))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.EMAIL_ALREADY_REGISTERED);
    }

    @Test
    @DisplayName("ID-001: All platform UserRoles persist cleanly against PostgreSQL CHECK constraints")
    void allUserRolesPersistCleanly() {
        int suffix = 10;
        for (UserRole role : UserRole.values()) {
            UserAccountView created = userLifecycleService.createPendingAccount(
                    "010987600" + suffix++,
                    null,
                    "$2a$12$hash",
                    "Role " + role.name(),
                    role
            );
            assertThat(created.role()).isEqualTo(role);
            assertThat(userRepository.findById(created.id())).isPresent();
        }
    }
}
