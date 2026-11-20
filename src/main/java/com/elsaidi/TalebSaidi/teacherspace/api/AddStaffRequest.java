package com.elsaidi.TalebSaidi.teacherspace.api;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record AddStaffRequest(
        @NotNull(message = "staffUserId must not be null")
        UUID staffUserId
) {
}
