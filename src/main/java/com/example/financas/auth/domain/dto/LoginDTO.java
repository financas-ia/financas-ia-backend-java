package com.example.financas.auth.domain.dto;

import com.example.financas.shared.normalization.IdentityNormalizer;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record LoginDTO(
        @NotBlank
        @Email
        @Size(max = 254)
        String email,

        @NotBlank
        String password
) {
    public LoginDTO {
        email = IdentityNormalizer.normalizeEmail(email);
    }
}
