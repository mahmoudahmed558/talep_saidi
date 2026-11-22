package com.elsaidi.TalebSaidi.audit.api;

import com.elsaidi.TalebSaidi.audit.application.AuditLogQueryService;
import com.elsaidi.TalebSaidi.audit.application.AuditLogWriter;
import com.elsaidi.TalebSaidi.common.audit.AuditRecordEvent;
import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.identity.api.UserAccountView;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.notification.application.NotificationService;
import com.elsaidi.TalebSaidi.notification.domain.NotificationType;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Integration and security verification test suite for:
 * <ul>
 *   <li><strong>AUD-001:</strong> Immutable append-only Audit Log, PII & Secret Redaction, Admin Query & RBAC</li>
 *   <li><strong>REV-004:</strong> In-app Notification Domain, User Isolation & Anti-IDOR, Unread Counting & Batch Acknowledgement</li>
 * </ul>
 */
@SpringBootTest
@EnabledIf("isPostgres18Available")
public class AuditAndNotificationIntegrationTest {

    private static Postgres18TestServer postgres;

    @Autowired private WebApplicationContext webApplicationContext;
    @Autowired private UserLifecycleService userLifecycleService;
    @Autowired private PasswordHashService passwordHashService;
    @Autowired private RateLimitStore rateLimitStore;
    @Autowired private AuditLogWriter auditLogWriter;
    @Autowired private AuditLogQueryService auditLogQueryService;
    @Autowired private NotificationService notificationService;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private TransactionTemplate transactionTemplate;

    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper();

    private static boolean seeded = false;
    private static UUID adminUserId;
    private static String adminToken;
    private static UUID teacherUserId;
    private static String teacherToken;
    private static UUID student1UserId;
    private static String student1Token;
    private static UUID student2UserId;
    private static String student2Token;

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
    void setUp() throws Exception {
        mockMvc = MockMvcBuilders
                .webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();

        rateLimitStore.resetLocalCounters();

        if (!seeded) {
            String pass = "StrongP@ssw0rd!123";
            String hash = passwordHashService.hash(pass);
            String runId = String.valueOf(System.currentTimeMillis()).substring(7);

            UserAccountView adm = userLifecycleService.createAccount("010" + runId + "01", "aud-adm-" + runId + "@test.com", hash, "مدير المنصة العام", UserRole.SUPER_ADMIN, true);
            adminUserId = adm.id();
            adminToken = loginAndGetToken("010" + runId + "01", pass);

            UserAccountView tch = userLifecycleService.createAccount("010" + runId + "02", "aud-tch-" + runId + "@test.com", hash, "مدرس الفيزياء", UserRole.TEACHER, true);
            teacherUserId = tch.id();
            teacherToken = loginAndGetToken("010" + runId + "02", pass);

            UserAccountView s1 = userLifecycleService.createAccount("010" + runId + "03", "aud-s1-" + runId + "@test.com", hash, "طالب أ", UserRole.STUDENT, true);
            student1UserId = s1.id();
            student1Token = loginAndGetToken("010" + runId + "03", pass);

            UserAccountView s2 = userLifecycleService.createAccount("010" + runId + "04", "aud-s2-" + runId + "@test.com", hash, "طالب ب", UserRole.STUDENT, true);
            student2UserId = s2.id();
            student2Token = loginAndGetToken("010" + runId + "04", pass);

            seeded = true;
        }
    }

    // =========================================================================
    // AUD-001 Tests: Audit Log Append-Only, PII & Secret Redaction, Admin Query
    // =========================================================================

    @Test
    @DisplayName("AUD-001: Direct database UPDATE and DELETE on audit_log must be rejected by append-only DB trigger")
    void auditLog_appendOnlyDbTriggerRejectsMutations() {
        // 1. Write an audit entry
        Map<String, Object> meta = Map.of("testKey", "initialValue");
        auditLogWriter.write(new AuditRecordEvent(
                adminUserId,
                UserRole.SUPER_ADMIN.name(),
                "SECURITY_CHECK_EVENT",
                "SECURITY_CONFIG",
                "CONF_01",
                "127.0.0.1",
                meta,
                Instant.now()
        ));

        Long lastId = jdbcTemplate.queryForObject(
                "SELECT id FROM audit_log WHERE action = 'SECURITY_CHECK_EVENT' ORDER BY id DESC LIMIT 1",
                Long.class
        );
        assertThat(lastId).isNotNull();

        // 2. Attempt direct UPDATE -> Expect PostgreSQL trigger abort
        assertThatThrownBy(() -> {
            transactionTemplate.execute(status -> {
                jdbcTemplate.update("UPDATE audit_log SET action = 'HACKED' WHERE id = ?", lastId);
                return null;
            });
        }).rootCause()
                .hasMessageContaining("audit_log is strictly append-only");

        // 3. Attempt direct DELETE -> Expect PostgreSQL trigger abort
        assertThatThrownBy(() -> {
            transactionTemplate.execute(status -> {
                jdbcTemplate.update("DELETE FROM audit_log WHERE id = ?", lastId);
                return null;
            });
        }).rootCause()
                .hasMessageContaining("audit_log is strictly append-only");
    }

    @Test
    @DisplayName("AUD-001: Audit log writer automatically redacts sensitive keys and masks phone numbers in metadata")
    void auditLog_redactsSensitiveKeysAndMasksPii() {
        Map<String, Object> sensitiveMeta = new HashMap<>();
        sensitiveMeta.put("password", "SuperSecretPassword123!");
        sensitiveMeta.put("userToken", "jwt.token.secret.signature");
        sensitiveMeta.put("otpCode", "987654");
        sensitiveMeta.put("clientSecret", "my-oauth-client-secret");
        sensitiveMeta.put("studentPhone", "01012345678");
        sensitiveMeta.put("publicReason", "Exam grade review");

        auditLogWriter.write(new AuditRecordEvent(
                adminUserId,
                UserRole.SUPER_ADMIN.name(),
                "SENSITIVE_AUDIT_ACTION",
                "USER_ACCOUNT",
                student1UserId.toString(),
                "192.168.1.50",
                sensitiveMeta,
                Instant.now()
        ));

        Long recordId = jdbcTemplate.queryForObject(
                "SELECT id FROM audit_log WHERE action = 'SENSITIVE_AUDIT_ACTION' ORDER BY id DESC LIMIT 1",
                Long.class
        );
        assertThat(recordId).isNotNull();

        var entry = auditLogQueryService.getAuditLogById(recordId);
        assertThat(entry).isNotNull();
        assertThat(entry.meta()).isNotNull();

        // Check secret keys are redacted
        assertThat(entry.meta().get("password")).isEqualTo("[REDACTED]");
        assertThat(entry.meta().get("userToken")).isEqualTo("[REDACTED]");
        assertThat(entry.meta().get("otpCode")).isEqualTo("[REDACTED]");
        assertThat(entry.meta().get("clientSecret")).isEqualTo("[REDACTED]");

        // Check PII phone is masked
        assertThat(entry.meta().get("studentPhone")).isEqualTo("010****5678");

        // Check non-sensitive value is intact
        assertThat(entry.meta().get("publicReason")).isEqualTo("Exam grade review");
    }

    @Test
    @DisplayName("AUD-001: Super Admin can list audit logs with pagination and filters")
    void adminAuditLogs_superAdminCanQueryWithFilters() throws Exception {
        mockMvc.perform(get("/api/v1/admin/audit-logs")
                        .header("Authorization", "Bearer " + adminToken)
                        .param("action", "SENSITIVE_AUDIT_ACTION")
                        .param("page", "0")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.items").isArray())
                .andExpect(jsonPath("$.data.items", hasSize(greaterThanOrEqualTo(1))))
                .andExpect(jsonPath("$.data.items[0].action").value("SENSITIVE_AUDIT_ACTION"))
                .andExpect(jsonPath("$.data.totalElements", greaterThanOrEqualTo(1)));
    }

    @Test
    @DisplayName("AUD-001: Super Admin can get single audit log entry; returns 404 for non-existent id")
    void adminAuditLogs_getByIdAnd404OnMissing() throws Exception {
        Long existingId = jdbcTemplate.queryForObject(
                "SELECT id FROM audit_log ORDER BY id DESC LIMIT 1",
                Long.class
        );
        assertThat(existingId).isNotNull();

        mockMvc.perform(get("/api/v1/admin/audit-logs/" + existingId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.id").value(existingId));

        mockMvc.perform(get("/api/v1/admin/audit-logs/999999999")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("AUD-001"));
    }

    @Test
    @DisplayName("AUD-001: Non-admin users (Student, Teacher, Anonymous) are strictly forbidden from audit log queries")
    void adminAuditLogs_rbacProtection() throws Exception {
        // Teacher -> 403
        mockMvc.perform(get("/api/v1/admin/audit-logs")
                        .header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isForbidden());

        // Student -> 403
        mockMvc.perform(get("/api/v1/admin/audit-logs")
                        .header("Authorization", "Bearer " + student1Token))
                .andExpect(status().isForbidden());

        // Unauthenticated -> 401
        mockMvc.perform(get("/api/v1/admin/audit-logs"))
                .andExpect(status().isUnauthorized());
    }

    // =========================================================================
    // REV-004 Tests: In-app Notification Domain, Isolation & IDOR, Badges
    // =========================================================================

    @Test
    @DisplayName("REV-004: In-app notification creation, unread badge counting, and pagination")
    void notifications_queryAndUnreadBadgeCounting() throws Exception {
        // Create 2 notifications for Student 1
        notificationService.createNotification(
                student1UserId,
                NotificationType.ASSESSMENT_GRADED,
                "تم تصحيح امتحان الكيمياء",
                "لقد حصلت على 48 من 50.",
                Map.of("examId", UUID.randomUUID().toString(), "score", 48)
        );
        notificationService.createNotification(
                student1UserId,
                NotificationType.HOMEWORK_ASSIGNED,
                "واجب جديد متاح",
                "تمت إضافة واجب جديد في مادة الفيزياء.",
                Map.of("courseId", UUID.randomUUID().toString())
        );

        // 1. Query notifications
        mockMvc.perform(get("/api/v1/notifications")
                        .header("Authorization", "Bearer " + student1Token)
                        .param("unreadOnly", "true")
                        .param("page", "0")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.items", hasSize(greaterThanOrEqualTo(2))))
                .andExpect(jsonPath("$.data.items[0].read").value(false))
                .andExpect(jsonPath("$.data.items[0].readAt").doesNotExist());

        // 2. Query unread count badge
        mockMvc.perform(get("/api/v1/notifications/unread-count")
                        .header("Authorization", "Bearer " + student1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.unreadCount", greaterThanOrEqualTo(2)));
    }

    @Test
    @DisplayName("REV-004: Mark single notification as read and verify idempotence")
    void notifications_markSingleAsReadAndIdempotence() throws Exception {
        Long notifId = notificationService.createNotification(
                student1UserId,
                NotificationType.SECURITY_ALERT,
                "تسجيل دخول جديد",
                "تم تسجيل الدخول من جهاز جديد.",
                Map.of("ip", "10.0.0.1")
        );

        // Mark as read
        mockMvc.perform(patch("/api/v1/notifications/" + notifId + "/read")
                        .header("Authorization", "Bearer " + student1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(notifId))
                .andExpect(jsonPath("$.data.read").value(true))
                .andExpect(jsonPath("$.data.readAt").isNotEmpty());

        // Repeating mark as read should be idempotent (succeed with 200 OK)
        mockMvc.perform(patch("/api/v1/notifications/" + notifId + "/read")
                        .header("Authorization", "Bearer " + student1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.read").value(true));
    }

    @Test
    @DisplayName("REV-004: Anti-IDOR: Student cannot read or acknowledge another student's notification (returns 404)")
    void notifications_antiIdorProtection() throws Exception {
        // Create notification belonging strictly to Student 2
        Long student2NotifId = notificationService.createNotification(
                student2UserId,
                NotificationType.ENROLLMENT_ACTIVATED,
                "تم تفعيل الكورس",
                "تم تفعيل اشتراكك في مادة الرياضيات.",
                Map.of("enrollmentId", UUID.randomUUID().toString())
        );

        // Student 1 attempts to mark Student 2's notification as read -> Must return 404 NOT_FOUND
        mockMvc.perform(patch("/api/v1/notifications/" + student2NotifId + "/read")
                        .header("Authorization", "Bearer " + student1Token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("REV-004"));

        // Student 2 can mark it as read successfully
        mockMvc.perform(patch("/api/v1/notifications/" + student2NotifId + "/read")
                        .header("Authorization", "Bearer " + student2Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(student2NotifId))
                .andExpect(jsonPath("$.data.read").value(true));
    }

    @Test
    @DisplayName("REV-004: Mark all notifications as read resets unread count to 0 without affecting other users")
    void notifications_markAllAsRead() throws Exception {
        // Create an unread notification for Student 1
        notificationService.createNotification(
                student1UserId,
                NotificationType.SYSTEM_ANNOUNCEMENT,
                "إشعار تحديث المنصة",
                "سيتم إجراء صيانة مجدولة الجمعة القادمة.",
                Map.of("scheduledDate", "2026-11-28")
        );

        // Create an unread notification for Student 2
        Long s2NotifId = notificationService.createNotification(
                student2UserId,
                NotificationType.SYSTEM_ANNOUNCEMENT,
                "إشعار خاص بالطالب ب",
                "تذكير بموعد المحاضرة.",
                Map.of()
        );

        // Student 1 marks all as read
        mockMvc.perform(post("/api/v1/notifications/read-all")
                        .header("Authorization", "Bearer " + student1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.markedCount", greaterThanOrEqualTo(1)));

        // Student 1 unread count is now 0
        mockMvc.perform(get("/api/v1/notifications/unread-count")
                        .header("Authorization", "Bearer " + student1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.unreadCount").value(0));

        // Student 2's unread count must NOT be affected
        mockMvc.perform(get("/api/v1/notifications/unread-count")
                        .header("Authorization", "Bearer " + student2Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.unreadCount", greaterThanOrEqualTo(1)));
    }

    @Test
    @DisplayName("REV-004: Unauthenticated access to notifications is strictly rejected with 401")
    void notifications_unauthenticatedReturns401() throws Exception {
        mockMvc.perform(get("/api/v1/notifications"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v1/notifications/unread-count"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(patch("/api/v1/notifications/1/read"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/notifications/read-all"))
                .andExpect(status().isUnauthorized());
    }

    private String loginAndGetToken(String phone, String password) throws Exception {
        String body = String.format("{\"phone\":\"%s\",\"password\":\"%s\"}", phone, password);
        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/accessToken/accessToken").asText();
    }
}
