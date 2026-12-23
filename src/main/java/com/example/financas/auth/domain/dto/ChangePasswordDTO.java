package com.example.financas.auth.domain.dto;

import com.example.financas.shared.validation.PasswordRules;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record ChangePasswordDTO(
        @NotBlank
        String currentPassword,
        @NotBlank
        @Pattern(regexp = PasswordRules.REGEXP, message = PasswordRules.MESSAGE)
        String newPassword,
        /** Opcional: refresh token da sessao atual, que e mantida; sem ele, todas as sessoes sao revogadas. */
        String refreshToken
) {
}
