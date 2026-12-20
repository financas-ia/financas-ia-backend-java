package com.example.financas.auth.domain.dto;

import com.example.financas.shared.normalization.IdentityNormalizer;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ChangeEmailRequestDTO(
        @NotBlank
        String currentPassword,
        @NotBlank
        @Email
        @Size(max = 254)
        String newEmail
) {
    public ChangeEmailRequestDTO {
        newEmail = IdentityNormalizer.normalizeEmail(newEmail);
    }
}
