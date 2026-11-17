package com.elsaidi.TalebSaidi.common.api;

import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/ping")
public class PingController {

    @Value("${spring.profiles.active:local}")
    private String activeProfile = "local";

    public PingController() {
    }

    public PingController(String activeProfile) {
        this.activeProfile = activeProfile != null ? activeProfile : "local";
    }

    @GetMapping
    public ResponseEntity<ApiResponse<Map<String, Object>>> ping() {
        Map<String, Object> data = new HashMap<>();
        data.put("status", "UP");
        data.put("app", "TalebSaidi");
        data.put("activeProfile", activeProfile != null ? activeProfile : "local");

        return ResponseEntity.ok(ApiResponse.success("Platform API v1 is active", data));
    }

    @PostMapping("/echo-validation")
    public ResponseEntity<ApiResponse<PingValidationRequest>> echoValidation(@Valid @RequestBody PingValidationRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Validation passed", request));
    }
}
