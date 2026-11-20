package com.elsaidi.TalebSaidi.teacherspace.api;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.identity.api.UserAccountView;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.teacherspace.application.TeacherSpaceService;
import com.elsaidi.TalebSaidi.teacherspace.domain.TeacherProfile;
import com.elsaidi.TalebSaidi.teacherspace.infrastructure.TeacherProfileRepository;
import com.elsaidi.TalebSaidi.teacherspace.infrastructure.TeacherStaffRepository;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Concurrency integration test proving that concurrent attempts to bind
 * the exact same assistant to multiple teachers cleanly resolve with exactly 1 winner
 * and N-1 conflicts, strictly enforced by PostgreSQL constraint ux_teacher_staff_user (TEN-002, BR-03).
 */
@SpringBootTest
@EnabledIf("isPostgres18Available")
class TeacherStaffConcurrencyIntegrationTest {

    private static Postgres18TestServer postgres;

    @Autowired private TeacherSpaceService teacherSpaceService;
    @Autowired private TeacherProfileRepository teacherProfileRepository;
    @Autowired private TeacherStaffRepository teacherStaffRepository;
    @Autowired private UserLifecycleService userLifecycleService;
    @Autowired private PasswordHashService passwordHashService;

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
    @DisplayName("TEN-002: 10 concurrent threads attempt to bind same assistant -> exactly 1 winner, 9 conflicts, 1 DB row")
    void concurrentStaffBinding_guaranteesSingleWinner() throws Exception {
        String pass = passwordHashService.hash("Secret#Pass123");

        // 1. Create 2 Teacher accounts + profiles
        UserAccountView teacher1User = userLifecycleService.createAccount(
                "01077661101", "t1@test.com", pass, "أستاذ أول", UserRole.TEACHER, true);
        TeacherProfile t1Profile = TeacherProfile.create(
                teacher1User.id(), "أستاذ أول", "teacher-concurrent-1", "فيزياء", null, 10000, 10);
        teacherProfileRepository.saveAndFlush(t1Profile);

        UserAccountView teacher2User = userLifecycleService.createAccount(
                "01077661102", "t2@test.com", pass, "أستاذ ثان", UserRole.TEACHER, true);
        TeacherProfile t2Profile = TeacherProfile.create(
                teacher2User.id(), "أستاذ ثان", "teacher-concurrent-2", "كيمياء", null, 10000, 10);
        teacherProfileRepository.saveAndFlush(t2Profile);

        // 2. Create the target MODERATOR user
        UserAccountView targetStaff = userLifecycleService.createAccount(
                "01077661103", "mod-target@test.com", pass, "المساعد المتنازع عليه", UserRole.MODERATOR, true);

        // 3. Prepare 10 concurrent tasks targeting both teachers
        int totalThreads = 10;
        ExecutorService executor = Executors.newFixedThreadPool(totalThreads);
        CountDownLatch startGate = new CountDownLatch(1);
        CountDownLatch endGate = new CountDownLatch(totalThreads);

        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger conflictCount = new AtomicInteger(0);
        List<Throwable> unexpectedErrors = Collections.synchronizedList(new ArrayList<>());

        for (int i = 0; i < totalThreads; i++) {
            final UUID targetTeacherId = (i % 2 == 0) ? teacher1User.id() : teacher2User.id();
            executor.submit(() -> {
                try {
                    startGate.await(); // wait for simultaneous release
                    teacherSpaceService.addStaffMember(targetTeacherId, targetStaff.id());
                    successCount.incrementAndGet();
                } catch (BusinessException ex) {
                    if (ex.getErrorCode() == ErrorCode.STAFF_ALREADY_ASSIGNED) {
                        conflictCount.incrementAndGet();
                    } else {
                        unexpectedErrors.add(ex);
                    }
                } catch (Throwable t) {
                    unexpectedErrors.add(t);
                } finally {
                    endGate.countDown();
                }
            });
        }

        // Release all threads simultaneously
        startGate.countDown();
        boolean completed = endGate.await(15, TimeUnit.SECONDS);
        executor.shutdown();

        // 4. Verification
        assertThat(completed).isTrue();
        assertThat(unexpectedErrors).isEmpty();
        assertThat(successCount.get())
                .as("Exactly one thread must succeed in binding the assistant")
                .isEqualTo(1);
        assertThat(conflictCount.get())
                .as("All 9 other threads must fail cleanly with STAFF_ALREADY_ASSIGNED conflict")
                .isEqualTo(totalThreads - 1);

        // 5. Database state verification: exactly 1 record in teacher_staff
        long dbStaffCount = teacherStaffRepository.findAll().stream()
                .filter(s -> s.getStaffUserId().equals(targetStaff.id()))
                .count();
        assertThat(dbStaffCount)
                .as("Database must contain exactly 1 row for this staff member")
                .isEqualTo(1L);
    }
}
