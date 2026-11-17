package com.elsaidi.TalebSaidi.common.api;

import com.elsaidi.TalebSaidi.common.exception.GlobalExceptionHandler;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ApiConventionsTest {

    private MockMvc mockMvc;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        PingController pingController = new PingController();
        mockMvc = MockMvcBuilders.standaloneSetup(pingController)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("GET /api/v1/ping should return standardized ApiResponse envelope")
    void ping_shouldReturnStandardizedApiResponse() throws Exception {
        mockMvc.perform(get("/api/v1/ping"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.message").value("Platform API v1 is active"))
                .andExpect(jsonPath("$.data.app").value("TalebSaidi"))
                .andExpect(jsonPath("$.data.status").value("UP"))
                .andExpect(jsonPath("$.timestamp").isNotEmpty());
    }

    @Test
    @DisplayName("POST /api/v1/ping/echo-validation with valid payload should pass validation")
    void echoValidation_withValidPayload_shouldSucceed() throws Exception {
        PingValidationRequest request = PingValidationRequest.builder()
                .name("أحمد الصعيدي")
                .phone("01012345678")
                .build();

        mockMvc.perform(post("/api/v1/ping/echo-validation")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.name").value("أحمد الصعيدي"))
                .andExpect(jsonPath("$.data.phone").value("01012345678"));
    }

    @Test
    @DisplayName("POST /api/v1/ping/echo-validation with invalid phone should return ApiError envelope")
    void echoValidation_withInvalidPhone_shouldReturnStandardApiError() throws Exception {
        PingValidationRequest request = PingValidationRequest.builder()
                .name("")
                .phone("12345")
                .build();

        mockMvc.perform(post("/api/v1/ping/echo-validation")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("GEN-002"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.fieldErrors.name").isNotEmpty())
                .andExpect(jsonPath("$.fieldErrors.phone").isNotEmpty())
                .andExpect(jsonPath("$.timestamp").isNotEmpty());
    }
}
