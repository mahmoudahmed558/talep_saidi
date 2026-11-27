package com.elsaidi.TalebSaidi.quality;

import com.elsaidi.TalebSaidi.assessment.domain.ExamResultPolicy;
import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.identity.api.UserAccountView;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.teacherspace.api.CreateTeacherSpaceRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Repair Wave 02 backend integration verification suite on real PostgreSQL 18.6:
 * <ul>
 *   <li><strong>ISS-05A:</strong> Course creation without manual {@code slug} (Arabic transliteration,
 *       per-tenant collision suffixing, explicit duplicate {@code 409 CAT-002}, invalid slug {@code 400 GEN-002},
 *       and cross-tenant slug isolation).</li>
 *   <li><strong>ISS-07A-1:</strong> End-to-end serialization/deserialization contract for all
 *       {@link ExamResultPolicy} enum values ({@code IMMEDIATE}, {@code AFTER_CLOSE}, {@code MANUAL}) and
 *       rejection of legacy invalid strings ({@code AFTER_EXAM_CLOSES}, {@code MANUAL_RELEASE}).</li>
 * </ul>
 */
@SpringBootTest
@EnabledIf("com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer#isAvailable")
@TestPropertySource(properties = "app.dev-seed.enabled=false")
class Wave02CourseSlugIntegrationTest {

    private static Postgres18TestServer postgres;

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
    static void configureDatasource(DynamicPropertyRegistry registry) {
        if (postgres != null) {
            registry.add("spring.datasource.url", postgres::getJdbcUrl);
            registry.add("spring.datasource.username", postgres::getUsername);
            registry.add("spring.datasource.password", postgres::getPassword);
        }
    }

    @Autowired private WebApplicationContext context;
    @Autowired private UserLifecycleService userLifecycleService;
    @Autowired private PasswordHashService passwordHashService;
    @Autowired private RateLimitStore rateLimitStore;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    @DisplayName("ISS-05A & ISS-07A-1: Arabic course auto-slug per tenant + ExamResultPolicy JSON contract for all 3 enum values")
    void arabicTitleWithoutSlug_andExamResultPolicyContract() throws Exception {
        MockMvc mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        rateLimitStore.resetLocalCounters();

        String runId = String.format(Locale.ROOT, "%06d", Math.abs(UUID.randomUUID().hashCode() % 800000) + 100000);
        String pass = "Wave02#SlugPass";
        String hash = passwordHashService.hash(pass);

        userLifecycleService.createAccount("010" + runId + "01", "w2-admin-" + runId + "@saidi.eg", hash, "مدير", UserRole.SUPER_ADMIN, true);
        String adminToken = login(mockMvc, "010" + runId + "01", pass);

        UserAccountView teacherA = userLifecycleService.createAccount("010" + runId + "02", "w2-a-" + runId + "@saidi.eg", hash, "أستاذ أ", UserRole.TEACHER, true);
        UserAccountView teacherB = userLifecycleService.createAccount("010" + runId + "03", "w2-b-" + runId + "@saidi.eg", hash, "أستاذ ب", UserRole.TEACHER, true);

        createTeacherSpace(mockMvc, adminToken, teacherA.id(), "مساحة أستاذ أ", "w2-ta-" + runId);
        createTeacherSpace(mockMvc, adminToken, teacherB.id(), "مساحة أستاذ ب", "w2-tb-" + runId);

        String tokenA = login(mockMvc, "010" + runId + "02", pass);
        String tokenB = login(mockMvc, "010" + runId + "03", pass);

        String body = "{\"title\":\"فيزياء ٣ ثانوي — الباب الأول\",\"gradeLevel\":\"SEC_3\",\"priceMinor\":15000,\"currency\":\"EGP\",\"description\":\"وصف\"}";

        MvcResult c1 = mockMvc.perform(post("/api/v1/teacher/courses")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn();
        String courseAId = objectMapper.readTree(c1.getResponse().getContentAsString()).at("/data/id").asText();
        String slug1 = objectMapper.readTree(c1.getResponse().getContentAsString()).at("/data/slug").asText();

        String slug2 = createAndGetSlug(mockMvc, tokenA, body);
        assertThat(slug1).matches("^[a-z0-9]+(?:-[a-z0-9]+)*$");
        assertThat(slug2).isEqualTo(slug1 + "-2");

        // Blank slug behaves identically to omitted slug
        String blankSlugBody = "{\"title\":\"فيزياء ٣ ثانوي — الباب الأول\",\"slug\":\"\",\"gradeLevel\":\"SEC_3\"}";
        assertThat(createAndGetSlug(mockMvc, tokenA, blankSlugBody)).isEqualTo(slug1 + "-3");

        // Explicit duplicate slug -> predictable 409 conflict (never 500)
        mockMvc.perform(post("/api/v1/teacher/courses")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"عنوان آخر\",\"slug\":\"" + slug1 + "\",\"gradeLevel\":\"SEC_3\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CAT-002"));

        // Invalid explicit slug -> 400 GEN-002 with fieldErrors.slug
        mockMvc.perform(post("/api/v1/teacher/courses")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"عنوان\",\"slug\":\"Bad Slug!\",\"gradeLevel\":\"SEC_3\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("GEN-002"))
                .andExpect(jsonPath("$.fieldErrors.slug").exists());

        // A different tenant can use the very same generated base slug (tenant isolation of uniqueness)
        assertThat(createAndGetSlug(mockMvc, tokenB, body)).isEqualTo(slug1);

        // ISS-07A-1: Serialization/deserialization contract for ALL canonical ExamResultPolicy values
        Instant startsAt = Instant.now().plus(1, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS);
        Instant endsAt = startsAt.plus(3, ChronoUnit.HOURS);

        for (ExamResultPolicy policy : ExamResultPolicy.values()) {
            String examPayload = String.format(Locale.ROOT,
                    "{\"courseId\":\"%s\",\"title\":\"امتحان عقد %s\",\"startsAt\":\"%s\",\"endsAt\":\"%s\",\"durationMin\":45,\"maxAttempts\":1,\"resultPolicy\":\"%s\",\"shuffleQuestions\":false,\"totalMarks\":0}",
                    courseAId, policy.name(), startsAt, endsAt, policy.name());

            MvcResult examRes = mockMvc.perform(post("/api/v1/teacher/assessments/exams")
                            .header("Authorization", "Bearer " + tokenA)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(examPayload))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.data.resultPolicy").value(policy.name()))
                    .andReturn();

            String examId = objectMapper.readTree(examRes.getResponse().getContentAsString()).at("/data/id").asText();
            mockMvc.perform(get("/api/v1/teacher/assessments/" + examId)
                            .header("Authorization", "Bearer " + tokenA))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.resultPolicy").value(policy.name()));
        }

        // Legacy mismatched frontend enum literals MUST be rejected cleanly with 400 GEN-002
        for (String legacyLiteral : new String[]{"AFTER_EXAM_CLOSES", "MANUAL_RELEASE"}) {
            String badPayload = String.format(Locale.ROOT,
                    "{\"courseId\":\"%s\",\"title\":\"امتحان مرفوض\",\"startsAt\":\"%s\",\"endsAt\":\"%s\",\"durationMin\":45,\"maxAttempts\":1,\"resultPolicy\":\"%s\"}",
                    courseAId, startsAt, endsAt, legacyLiteral);
            mockMvc.perform(post("/api/v1/teacher/assessments/exams")
                            .header("Authorization", "Bearer " + tokenA)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(badPayload))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("GEN-002"));
        }
    }

    private void createTeacherSpace(MockMvc mockMvc, String adminToken, UUID teacherId, String displayName, String slug) throws Exception {
        mockMvc.perform(post("/api/v1/admin/teachers")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                teacherId, displayName, slug, "فيزياء", "نبذة", 5000, 10))))
                .andExpect(status().isCreated());
    }

    private String createAndGetSlug(MockMvc mockMvc, String token, String body) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/teacher/courses")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/slug").asText();
    }

    private String login(MockMvc mockMvc, String phone, String rawPassword) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"" + phone + "\",\"password\":\"" + rawPassword + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/accessToken/accessToken").asText();
    }
}
