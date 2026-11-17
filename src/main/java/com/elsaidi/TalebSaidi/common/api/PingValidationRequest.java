package com.elsaidi.TalebSaidi.common.api;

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
public class PingValidationRequest {

    @NotBlank(message = "Name is required and cannot be blank")
    private String name;

    @NotBlank(message = "Phone number is required")
    @Pattern(regexp = "^01[0125][0-9]{8}$", message = "Phone must be a valid 11-digit Egyptian mobile number starting with 010, 011, 012, or 015")
    private String phone;
}
