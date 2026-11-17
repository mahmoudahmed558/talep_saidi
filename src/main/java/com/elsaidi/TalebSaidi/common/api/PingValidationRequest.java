package com.elsaidi.TalebSaidi.common.api;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "طلب فحص التحقق من صحة البيانات والاتصال")
public class PingValidationRequest {

    @Schema(description = "الاسم الكامل", example = "أحمد الصعيدي")
    @NotBlank(message = "Name is required and cannot be blank")
    private String name;

    @Schema(description = "رقم الهاتف المحمول المصري (11 رقم يبدأ بـ 010 أو 011 أو 012 أو 015)", example = "01012345678")
    @NotBlank(message = "Phone number is required")
    @Pattern(regexp = "^01[0125][0-9]{8}$", message = "Phone must be a valid 11-digit Egyptian mobile number starting with 010, 011, 012, or 015")
    private String phone;
}
