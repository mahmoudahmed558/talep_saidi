package com.elsaidi.TalebSaidi.media.application;

import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.identity.api.UserAccountView;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.media.infrastructure.video.MockVideoProvider;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the scheduled safety net reconciles in-flight/stuck video transcoding jobs (MED-004).
 */
@SpringBootTest
@EnabledIf("isPostgres18Available")
class StaleVideoSafetyNetTest {

    private static Postgres18TestServer postgres;

    @Autowired private StaleVideoProcessingSafetyNet safetyNet;
    @Autowired private VideoProvider videoProvider;
    @Autowired private JdbcClient jdbcClient;
    @Autowired private UserLifecycleService userLifecycleService;
    @Autowired private PasswordHashService passwordHashService;

    private static boolean fixtureReady = false;
    private static UUID teacherId;

    static boolean isPostgres18Available() {
        return Postgres18TestServer.isAvailable();
    }

    @BeforeAll
    static void startPostgres() {
        fixtureReady = false;
        postgres = Postgres18TestServer.start();
    }

    @AfterAll
    static void stopPostgres() {
        fixtureReady = false;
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

    @BeforeEach
    void setUp() {
        if (!fixtureReady) {
            String hash = passwordHashService.hash("TestPass#2026");
            String phone = "0109" + String.format("%07d", Math.abs(UUID.randomUUID().hashCode() % 10000000));
            UserAccountView t = userLifecycleService.createAccount(phone, "safety-" + UUID.randomUUID() + "@test.com", hash, "Safety Teacher", UserRole.TEACHER, true);
            teacherId = t.id();

            jdbcClient.sql("""
                    INSERT INTO teacher_profiles (user_id, display_name, slug, subject, bio)
                    VALUES (:uid, 'أستاذ الأمان', :slug, 'فيزياء', 'أستاذ')
                    ON CONFLICT (user_id) DO NOTHING
                    """)
                    .param("uid", teacherId)
                    .param("slug", "safety-" + UUID.randomUUID().toString().substring(0, 8))
                    .update();

            fixtureReady = true;
        }
    }

    @Test
    @DisplayName("MED-004: Stale video in UPLOADING/PROCESSING older than 30m is reconciled to READY by safety net")
    void stalePendingVideoIsReconciledToReady() {
        UUID assetId = UUID.randomUUID();
        UploadTicket ticket = videoProvider.createUpload(CreateUploadCommand.ofTitle("فيديو قديم معلق"));
        String pvid = ticket.providerVideoId();
        Instant fortyMinutesAgo = Instant.now().minus(40, ChronoUnit.MINUTES);

        // Insert stale row into video_assets
        jdbcClient.sql("""
                INSERT INTO video_assets (id, teacher_id, provider, provider_video_id, title, status, uploaded_by, created_at, updated_at)
                VALUES (:id, :tid, 'mock', :pvid, 'فيديو قديم معلق', 'UPLOADING', :tid, :created, :created)
                """)
                .param("id", assetId)
                .param("tid", teacherId)
                .param("pvid", pvid)
                .param("created", Timestamp.from(fortyMinutesAgo))
                .update();

        // Simulate provider reporting READY with duration 520s
        if (videoProvider instanceof MockVideoProvider mockProvider) {
            mockProvider.simulateState(pvid, VideoProcessingStatus.READY, 100, 520, 60000000L, List.of("720p", "480p"), null);
        }

        // Trigger safety net reconciliation
        safetyNet.reconcileStaleVideos();

        // Verify DB row is updated to READY with duration
        var row = jdbcClient.sql("SELECT status, duration_sec FROM video_assets WHERE id = :id")
                .param("id", assetId)
                .query()
                .singleRow();

        assertThat(row.get("status")).isEqualTo("READY");
        assertThat(((Number) row.get("duration_sec")).intValue()).isEqualTo(520);
    }

    @Test
    @DisplayName("MED-004: Stale video with remote FAILED status is reconciled to FAILED with reason")
    void stalePendingVideoIsReconciledToFailed() {
        UUID assetId = UUID.randomUUID();
        UploadTicket ticket = videoProvider.createUpload(CreateUploadCommand.ofTitle("فيديو فاشل معلق"));
        String pvid = ticket.providerVideoId();
        Instant fiftyMinutesAgo = Instant.now().minus(50, ChronoUnit.MINUTES);

        jdbcClient.sql("""
                INSERT INTO video_assets (id, teacher_id, provider, provider_video_id, title, status, uploaded_by, created_at, updated_at)
                VALUES (:id, :tid, 'mock', :pvid, 'فيديو فاشل معلق', 'PROCESSING', :tid, :created, :created)
                """)
                .param("id", assetId)
                .param("tid", teacherId)
                .param("pvid", pvid)
                .param("created", Timestamp.from(fiftyMinutesAgo))
                .update();

        if (videoProvider instanceof MockVideoProvider mockProvider) {
            mockProvider.simulateState(pvid, VideoProcessingStatus.FAILED, 50, null, null, List.of(), "Transcode server out of memory");
        }

        safetyNet.reconcileStaleVideos();

        var row = jdbcClient.sql("SELECT status, failure_reason FROM video_assets WHERE id = :id")
                .param("id", assetId)
                .query()
                .singleRow();

        assertThat(row.get("status")).isEqualTo("FAILED");
        assertThat((String) row.get("failure_reason")).contains("Transcode server out of memory");
    }
}
