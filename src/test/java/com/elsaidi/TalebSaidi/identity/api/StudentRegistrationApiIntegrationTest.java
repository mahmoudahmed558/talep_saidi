package com.elsaidi.TalebSaidi.identity.api;

import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.identity.application.OtpChallengeService;
import com.elsaidi.TalebSaidi.identity.domain.GradeLevel;
import com.elsaidi.TalebSaidi.identity.domain.User;
import com.elsaidi.TalebSaidi.identity.domain.UserStatus;
import com.elsaidi.TalebSaidi.identity.infrastructure.UserRepository;
import com.elsaidi.TalebSaidi.identity.infrastructure.sms.MockLoggingSmsProvider;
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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@EnabledIf("isPostgres18Available")
class StudentRegistrationApiIntegrationTest {

    private static Postgres18TestServer postgres;

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private MockLoggingSmsProvider mockLoggingSmsProvider;

    @Autowired
    private OtpChallengeService otpChallengeService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private MockMvc mockMvc;
    private ObjectMapper objectMapper;
    private Instant baseTime;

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
        objectMapper = new ObjectMapper();
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
        mockLoggingSmsProvider.clear();
        baseTime = Instant.parse("2026-11-19T16:30:00Z");
        otpChallengeService.setClock(Clock.fixed(baseTime, ZoneOffset.UTC));
    }

    private void advanceClock(Duration duration) {
        baseTime = baseTime.plus(duration);
        otpChallengeService.setClock(Clock.fixed(baseTime, ZoneOffset.UTC));
    }

    @Test
    @DisplayName("ID-005: Complete Student Registration journey (POST /register -> PENDING + BCrypt + OTP -> POST /register/verify -> ACTIVE)")
    void completeStudentRegistrationAndVerificationJourney() throws Exception {
        StudentRegistrationRequest registerReq = new StudentRegistrationRequest(
                "01012340501",
                "محمد محمود الصعيدي",
                "StrongPass#2026",
                GradeLevel.SEC_3,
                "أسيوط",
                "01112340501",
                "student501@saidi.com"
        );

        String registerResponseJson = mockMvc.perform(post("/api/v1/auth/register/student")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(registerReq)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.userId").isNotEmpty())
                .andExpect(jsonPath("$.data.phone").value("+201012340501"))
                .andExpect(jsonPath("$.data.maskedPhone").value("+2010****0501"))
                .andExpect(jsonPath("$.data.fullName").value("محمد محمود الصعيدي"))
                .andExpect(jsonPath("$.data.role").value("STUDENT"))
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.data.gradeLevel").value("SEC_3"))
                .andExpect(jsonPath("$.data.governorate").value("أسيوط"))
                .andExpect(jsonPath("$.data.maskedParentPhone").value("+2011****0501"))
                .andExpect(jsonPath("$.data.otpDelivery.status").value("DISPATCHED"))
                .andReturn().getResponse().getContentAsString();

        // Security assertion: response payload must NEVER expose password or OTP code
        String dispatchedCode = mockLoggingSmsProvider.getLatestCode("01012340501").orElseThrow();
        assertThat(registerResponseJson)
                .doesNotContain("StrongPass#2026")
                .doesNotContain(dispatchedCode);

        // Verify persisted PostgreSQL state before OTP verification
        User pendingUser = userRepository.findWithProfileByPhone("+201012340501").orElseThrow();
        assertThat(pendingUser.getStatus()).isEqualTo(UserStatus.PENDING);
        assertThat(pendingUser.getPhoneVerifiedAt()).isNull();
        assertThat(passwordEncoder.matches("StrongPass#2026", pendingUser.getPasswordHash())).isTrue();
        assertThat(pendingUser.getStudentProfile()).isNotNull();
        assertThat(pendingUser.getStudentProfile().getGradeLevel()).isEqualTo(GradeLevel.SEC_3);
        assertThat(pendingUser.getStudentProfile().getGovernorate()).isEqualTo("أسيوط");
        assertThat(pendingUser.getStudentProfile().getParentPhone()).isEqualTo("+201112340501");

        // Step 2: Verify OTP using formatted phone
        advanceClock(Duration.ofSeconds(15));
        VerifyRegistrationOtpRequest verifyReq = new VerifyRegistrationOtpRequest(
                "+20 10 1234 0501",
                dispatchedCode
        );

        mockMvc.perform(post("/api/v1/auth/register/verify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(verifyReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.id").value(pendingUser.getId().toString()))
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.phoneVerifiedAt").isNotEmpty());

        User activeUser = userRepository.findWithProfileByPhone("+201012340501").orElseThrow();
        assertThat(activeUser.getStatus()).isEqualTo(UserStatus.ACTIVE);
        assertThat(activeUser.getPhoneVerifiedAt()).isEqualTo(baseTime);
    }

    @Test
    @DisplayName("ID-005: Prevents duplicate phone registration across all equivalent Egyptian formats (01x, +20, Arabic digits)")
    void preventsDuplicatePhoneAcrossEquivalentFormats() throws Exception {
        StudentRegistrationRequest first = new StudentRegistrationRequest(
                "01012340502",
                "طالب أول",
                "Password123!",
                GradeLevel.SEC_1,
                "سوهاج",
                null,
                "unique502@saidi.com"
        );

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(first)))
                .andExpect(status().isCreated());

        // Attempt duplicate with +20 international format
        StudentRegistrationRequest dupIntl = new StudentRegistrationRequest(
                "+201012340502",
                "طالب مكرر دولي",
                "Password123!",
                GradeLevel.SEC_2,
                "قنا",
                null,
                null
        );

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(dupIntl)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDN-002"))
                .andExpect(jsonPath("$.status").value(409));

        // Attempt duplicate with Eastern Arabic-Indic numerals
        StudentRegistrationRequest dupArabic = new StudentRegistrationRequest(
                "٠١٠١٢٣٤٠٥٠٢",
                "طالب مكرر عربي",
                "Password123!",
                GradeLevel.SEC_2,
                "الأقصر",
                null,
                null
        );

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(dupArabic)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDN-002"));

        // Attempt duplicate email (case-insensitive) with a new phone
        StudentRegistrationRequest dupEmail = new StudentRegistrationRequest(
                "01012340599",
                "طالب إيميل مكرر",
                "Password123!",
                GradeLevel.SEC_1,
                "أسوان",
                null,
                "UNIQUE502@SAIDI.COM"
        );

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(dupEmail)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDN-003"));
    }

    @Test
    @DisplayName("ID-005: DTO Bean Validation rejects invalid phone, weak password, missing fields, and self-parent phone")
    void validatesDtoFieldsAndRejectsSelfParentPhone() throws Exception {
        StudentRegistrationRequest invalidDto = new StudentRegistrationRequest(
                "01312345678", // Invalid Egyptian carrier 013
                "أ",           // Too short (< 3 chars)
                "short",       // Too short (< 8 chars)
                null,          // Missing gradeLevel
                "",            // Blank governorate
                "0223456789",  // Landline parent phone
                "not-an-email"
        );

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalidDto)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("GEN-002"))
                .andExpect(jsonPath("$.fieldErrors.phone").isNotEmpty())
                .andExpect(jsonPath("$.fieldErrors.fullName").isNotEmpty())
                .andExpect(jsonPath("$.fieldErrors.password").isNotEmpty())
                .andExpect(jsonPath("$.fieldErrors.gradeLevel").isNotEmpty())
                .andExpect(jsonPath("$.fieldErrors.governorate").isNotEmpty())
                .andExpect(jsonPath("$.fieldErrors.parentPhone").isNotEmpty())
                .andExpect(jsonPath("$.fieldErrors.email").isNotEmpty());

        // Self-parent phone check (student enters their own phone as parentPhone)
        StudentRegistrationRequest selfParent = new StudentRegistrationRequest(
                "01012340504",
                "طالب ولي أمر نفسه",
                "ValidPassword123",
                GradeLevel.SEC_3,
                "المنيا",
                "+201012340504",
                null
        );

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(selfParent)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("GEN-002"));
    }

    @Test
    @DisplayName("ID-005: Wrong OTP keeps account PENDING; verifying an already-ACTIVE account returns 400 IDN-004")
    void wrongOtpKeepsAccountPendingAndReverifyActiveRejected() throws Exception {
        String phone = "01212340505";
        StudentRegistrationRequest req = new StudentRegistrationRequest(
                phone,
                "طالب اختبار التحقق",
                "ValidPassword123",
                GradeLevel.SEC_2,
                "قنا",
                null,
                null
        );

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated());

        String realCode = mockLoggingSmsProvider.getLatestCode(phone).orElseThrow();
        String wrongCode = realCode.equals("000000") ? "999999" : "000000";

        // Submit wrong OTP -> 400 SEC-006
        mockMvc.perform(post("/api/v1/auth/register/verify-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new VerifyRegistrationOtpRequest(phone, wrongCode))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SEC-006"));

        // Account must still be PENDING in PostgreSQL
        User stillPending = userRepository.findWithProfileByPhone("+201212340505").orElseThrow();
        assertThat(stillPending.getStatus()).isEqualTo(UserStatus.PENDING);

        // Submit valid OTP -> 200 OK -> ACTIVE
        mockMvc.perform(post("/api/v1/auth/register/verify-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new VerifyRegistrationOtpRequest(phone, realCode))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));

        // Attempting to verify an already-ACTIVE account -> 400 IDN-004
        mockMvc.perform(post("/api/v1/auth/register/verify-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new VerifyRegistrationOtpRequest(phone, realCode))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("IDN-004"));
    }

    @Test
    @DisplayName("ID-005: SMS provider failure rolls back student creation so phone is not locked without an OTP")
    void smsProviderFailureRollsBackPendingUserCreation() throws Exception {
        String phone = "01512340506";
        mockLoggingSmsProvider.setSimulateFailureForPhone(phone, true);

        StudentRegistrationRequest req = new StudentRegistrationRequest(
                phone,
                "طالب فشل الرسالة",
                "ValidPassword123",
                GradeLevel.SEC_3,
                "أسوان",
                null,
                null
        );

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("GEN-001"));

        // Transaction rolled back: no stranded user row in PostgreSQL
        assertThat(userRepository.existsByPhone("+201512340506")).isFalse();
    }

    @Test
    @DisplayName("ID-005: Resend OTP enforces 60s cooldown (429 SEC-007) and succeeds after cooldown for PENDING account")
    void resendOtpEnforcesCooldownAndSucceedsAfterWindow() throws Exception {
        String phone = "01112340507";
        StudentRegistrationRequest req = new StudentRegistrationRequest(
                phone,
                "طالب إعادة الإرسال",
                "ValidPassword123",
                GradeLevel.SEC_1,
                "أسيوط",
                null,
                null
        );

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated());

        // Immediate resend within 60s -> 429 Too Many Requests (SEC-007)
        advanceClock(Duration.ofSeconds(15));
        mockMvc.perform(post("/api/v1/auth/register/resend-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ResendRegistrationOtpRequest(phone))))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("SEC-007"));

        // Advance past 60s total cooldown -> resend succeeds
        advanceClock(Duration.ofSeconds(46));
        mockMvc.perform(post("/api/v1/auth/register/resend-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ResendRegistrationOtpRequest(phone))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.status").value("DISPATCHED"));

        assertThat(mockLoggingSmsProvider.getDispatchCount(phone)).isEqualTo(2);
    }
}
