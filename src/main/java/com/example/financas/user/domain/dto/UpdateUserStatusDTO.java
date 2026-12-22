package com.example.financas.user.domain.dto;

import com.example.financas.user.domain.enums.UserStatus;
import jakarta.validation.constraints.NotNull;

public record UpdateUserStatusDTO(
        @NotNull(message = "Status is required")
        UserStatus status
) {
}
