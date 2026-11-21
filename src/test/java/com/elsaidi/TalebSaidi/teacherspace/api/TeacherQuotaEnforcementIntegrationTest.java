package com.elsaidi.TalebSaidi.teacherspace.api;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.security.PermissionBundle;
import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.common.security.TeacherQuotaGuard;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.identity.api.LoginRequest;
import com.elsaidi.TalebSaidi.identity.api.UserAccountView;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.GradeLevel;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Integration test for TEN-006 (Teacher Space Quotas):
 * verifies server-side enforcement across allowed vs exceeded limits for staff seats,
 * distinct enrolled students, video asset count, and video total duration minutes,
 * plus admin-only dynamic limit updates and usage telemetry endpoints.
 */
@SpringBootTest
@EnabledIf("isPostgres18Available")
class TeacherQuotaEnforcementIntegrationTest {

    private static Postgres18TestServer postgres;

    @Autowired private WebApplicationContext webApplicationContext;
    @Autowired private UserLifecycleService userLifecycleService;
    @Autowired private PasswordHashService passwordHashService;
    @Autowired private RateLimitStore rateLimitStore;
    @Autowired private TeacherQuotaGuard teacherQuotaGuard;
    @Autowired private JdbcClient jdbcClient;

    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper();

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

    @BeforeEach
    void setUp() {
        rateLimitStore.resetLocalCounters();
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    @Test
    @DisplayName("TEN-006: Quotas strictly enforced server-side (allowed vs exceeded) across staff, students, and video limits")
    void serverSideQuotaEnforcement_allowedAndExceeded() throws Exception {
        String pass = "QuotaPass#2026";
        String hash = passwordHashService.hash(pass);

        userLifecycleService.createAccount("01033221101", "q-sa@test.com", hash, "Super Admin", UserRole.SUPER_ADMIN, true);
        String adminToken = loginAndGetToken("01033221101", pass);

        UserAccountView teacher = userLifecycleService.createAccount("01033221102", "q-t@test.com", hash, "أ. سامح", UserRole.TEACHER, true);
        String teacherToken = loginAndGetToken("01033221102", pass);

        UserAccountView s1 = userLifecycleService.createStudentAccount("01033221103", null, hash, "طالب 1", GradeLevel.SEC_3, "أسيوط", null, true);
        UserAccountView s2 = userLifecycleService.createStudentAccount("01033221104", null, hash, "طالب 2", GradeLevel.SEC_3, "قنا", null, true);
        UserAccountView s3 = userLifecycleService.createStudentAccount("01033221105", null, hash, "طالب 3", GradeLevel.SEC_3, "سوهاج", null, true);

        // 1. Provision space with tight quotas: maxStudents=2, maxStaff=1, maxVideoAssets=2, maxVideoMinutes=10
        mockMvc.perform(post("/api/v1/admin/teachers")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                teacher.id(), "أ. سامح", "sameh-quota", "إنجليزي", null, 2, 1, 2, 10))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.maxStudents").value(2))
                .andExpect(jsonPath("$.data.maxStaff").value(1))
                .andExpect(jsonPath("$.data.maxVideoAssets").value(2))
                .andExpect(jsonPath("$.data.maxVideoMinutes").value(10));

        // 2. Non-admin (Teacher) CANNOT modify their own quotas (403 FORBIDDEN)
        mockMvc.perform(patch("/api/v1/admin/teachers/" + teacher.id() + "/limits")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateTeacherLimitsRequest(99999, 50, 5000, 99999))))
                .andExpect(status().isForbidden());

        // 3. STAFF QUOTA: 1st invite allowed, 2nd invite rejected (409 TEN-004)
        mockMvc.perform(post("/api/v1/teacher/staff/invite")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new InviteStaffRequest(
                                "مساعد 1", "01033221151", null, "ModPass#2026", PermissionBundle.CONTENT, null))))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/teacher/staff/invite")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new InviteStaffRequest(
                                "مساعد 2", "01033221152", null, "ModPass#2026", PermissionBundle.CONTENT, null))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TEN-004"));

        // 4. STUDENT QUOTA: seed 2 courses for teacher, enroll s1 & s2 -> allowed; re-enroll s1 -> allowed; enroll s3 -> EXCEEDED!
        UUID course1 = insertCourse(teacher.id(), "course-1");
        UUID course2 = insertCourse(teacher.id(), "course-2");

        teacherQuotaGuard.assertCanEnrollNewStudent(teacher.id(), s1.id());
        insertEnrollment(s1.id(), course1);

        teacherQuotaGuard.assertCanEnrollNewStudent(teacher.id(), s2.id());
        insertEnrollment(s2.id(), course1);

        // Re-enrolling s1 in course2 consumes 0 additional distinct student seats -> ALLOWED
        teacherQuotaGuard.assertCanEnrollNewStudent(teacher.id(), s1.id());
        insertEnrollment(s1.id(), course2);

        // New student s3 hits ceiling maxStudents=2 -> REJECTED (TEN-012)
        assertThatThrownBy(() -> teacherQuotaGuard.assertCanEnrollNewStudent(teacher.id(), s3.id()))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.STUDENT_QUOTA_EXCEEDED);

        // 5. VIDEO QUOTA: maxVideoAssets=2, maxVideoMinutes=10 (600s)
        teacherQuotaGuard.assertCanUploadVideo(teacher.id(), 240); // 4 min -> OK
        insertVideoAsset(teacher.id(), "vid-1", 240, "READY");

        // Adding 7 more minutes (420s -> total 660s > 600s) -> EXCEEDED (TEN-013)
        assertThatThrownBy(() -> teacherQuotaGuard.assertCanUploadVideo(teacher.id(), 420))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VIDEO_QUOTA_EXCEEDED);

        // Adding 3 minutes (180s -> total 420s <= 600s, count 1 -> 2) -> OK
        teacherQuotaGuard.assertCanUploadVideo(teacher.id(), 180);
        insertVideoAsset(teacher.id(), "vid-2", 180, "READY");

        // Failed video upload does NOT consume asset count or duration
        insertVideoAsset(teacher.id(), "vid-failed", 9999, "FAILED");

        // Adding 3rd valid video (even 30s, under duration cap) exceeds maxVideoAssets=2 -> EXCEEDED (TEN-013)
        assertThatThrownBy(() -> teacherQuotaGuard.assertCanUploadVideo(teacher.id(), 30))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VIDEO_QUOTA_EXCEEDED);

        // 6. Inspect live quota telemetry on both Teacher and Admin endpoints
        mockMvc.perform(get("/api/v1/teacher/quotas")
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.maxStudents").value(2))
                .andExpect(jsonPath("$.data.usedStudents").value(2))
                .andExpect(jsonPath("$.data.maxStaff").value(1))
                .andExpect(jsonPath("$.data.usedStaff").value(1))
                .andExpect(jsonPath("$.data.maxVideoAssets").value(2))
                .andExpect(jsonPath("$.data.usedVideoAssets").value(2))
                .andExpect(jsonPath("$.data.maxVideoMinutes").value(10))
                .andExpect(jsonPath("$.data.usedVideoSeconds").value(420));

        // 7. Admin expands all limits -> previously rejected additions now succeed!
        mockMvc.perform(patch("/api/v1/admin/teachers/" + teacher.id() + "/limits")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateTeacherLimitsRequest(100, 3, 50, 1000))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.maxVideoAssets").value(50))
                .andExpect(jsonPath("$.data.maxVideoMinutes").value(1000));

        mockMvc.perform(get("/api/v1/admin/teachers/" + teacher.id() + "/quotas")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.maxStudents").value(100));

        teacherQuotaGuard.assertCanEnrollNewStudent(teacher.id(), s3.id());
        teacherQuotaGuard.assertCanUploadVideo(teacher.id(), 600);
        mockMvc.perform(post("/api/v1/teacher/staff/invite")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new InviteStaffRequest(
                                "مساعد 2", "01033221152", null, "ModPass#2026", PermissionBundle.CONTENT, null))))
                .andExpect(status().isCreated());
    }

    private UUID insertCourse(UUID teacherId, String slug) {
        UUID id = UUID.randomUUID();
        jdbcClient.sql("""
                        INSERT INTO courses (id, teacher_id, title, slug, grade_level, price_minor, currency, status, created_by, approved_by, approved_at, published_by, published_at, created_at, updated_at, version)
                        VALUES (:id, :teacherId, :title, :slug, 'SEC_3', 0, 'EGP', 'PUBLISHED', :teacherId, :teacherId, now(), :teacherId, now(), now(), now(), 0)
                        """)
                .param("id", id)
                .param("teacherId", teacherId)
                .param("title", "Course " + slug)
                .param("slug", slug)
                .update();
        return id;
    }

    private void insertEnrollment(UUID studentId, UUID courseId) {
        jdbcClient.sql("""
                        INSERT INTO enrollments (id, student_id, course_id, source, status, starts_at, created_at)
                        VALUES (:id, :studentId, :courseId, 'CODE', 'ACTIVE', now(), now())
                        """)
                .param("id", UUID.randomUUID())
                .param("studentId", studentId)
                .param("courseId", courseId)
                .update();
    }

    private void insertVideoAsset(UUID teacherId, String providerVideoId, int durationSec, String status) {
        jdbcClient.sql("""
                        INSERT INTO video_assets (id, teacher_id, provider, provider_video_id, title, duration_sec, status, uploaded_by, created_at)
                        VALUES (:id, :teacherId, 'MOCK', :pvid, :title, :dur, :status, :teacherId, :now)
                        """)
                .param("id", UUID.randomUUID())
                .param("teacherId", teacherId)
                .param("pvid", providerVideoId + "-" + UUID.randomUUID())
                .param("title", "Video " + providerVideoId)
                .param("dur", durationSec)
                .param("status", status)
                .param("now", java.sql.Timestamp.from(Instant.now()))
                .update();
    }

    private String loginAndGetToken(String phone, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(phone, password))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString())
                .at("/data/accessToken/accessToken").asText();
    }
}
