package com.example.financas.auth.domain.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record ChangePasswordDTO(
        @NotBlank
        String currentPassword,
        @NotBlank
        @Pattern(
                regexp = "^(?=.*[A-Za-z])(?=.*\\d)[\\x21-\\x7E]{8,72}$",
                message = "A senha deve ter de 8 a 72 caracteres ASCII imprimiveis (simbolos permitidos, sem espacos), com pelo menos uma letra e um numero"
        )
        String newPassword,
        /** Opcional: refresh token da sessao atual, que e mantida; sem ele, todas as sessoes sao revogadas. */
        String refreshToken
) {
}
