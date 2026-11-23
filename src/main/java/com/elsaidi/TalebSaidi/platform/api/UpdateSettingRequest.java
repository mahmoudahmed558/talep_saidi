package com.elsaidi.TalebSaidi.platform.api;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record UpdateSettingRequest(
        @NotNull(message = "Setting value must not be null")
        String value,

        Long expectedVersion,

        @Size(max = 500, message = "Reason cannot exceed 500 characters")
        String reason
) {
}
