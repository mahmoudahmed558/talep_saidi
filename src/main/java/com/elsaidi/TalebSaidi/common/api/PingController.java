package com.elsaidi.TalebSaidi.common.api;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;

@Tag(name = "System Ping & Health", description = "واجهات فحص جاهزية النظام والتحقق من اتفاقيات الـ REST API")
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

    @Operation(summary = "فحص الاتصال وحالة الخادم", description = "يعيد كائن استجابة موحد ApiResponse بحالة الخادم والبروفايل النشط")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "الخادم يعمل بنجاح")
    })
    @GetMapping
    public ResponseEntity<com.elsaidi.TalebSaidi.common.api.ApiResponse<Map<String, Object>>> ping() {
        Map<String, Object> data = new HashMap<>();
        data.put("status", "UP");
        data.put("app", "TalebSaidi");
        data.put("activeProfile", activeProfile != null ? activeProfile : "local");

        return ResponseEntity.ok(com.elsaidi.TalebSaidi.common.api.ApiResponse.success("Platform API v1 is active", data));
    }

    @Operation(summary = "فحص التحقق من المدخلات (Validation Test)", description = "يختبر فحص القيود على رقم الهاتف والاسم ويعيد أخطاء موحدة ApiError عند الفشل")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "المدخلات صالحة ومطابقة للشروط"),
            @ApiResponse(responseCode = "400", description = "فشل التحقق من المدخلات وتفاصيل الحقول غير الصالحة",
                    content = @Content(schema = @Schema(implementation = ApiError.class)))
    })
    @PostMapping("/echo-validation")
    public ResponseEntity<com.elsaidi.TalebSaidi.common.api.ApiResponse<PingValidationRequest>> echoValidation(@Valid @RequestBody PingValidationRequest request) {
        return ResponseEntity.ok(com.elsaidi.TalebSaidi.common.api.ApiResponse.success("Validation passed", request));
    }
}
