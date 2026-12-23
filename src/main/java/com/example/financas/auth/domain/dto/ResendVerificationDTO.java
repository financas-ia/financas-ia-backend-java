package com.example.financas.auth.domain.dto;

import com.example.financas.shared.normalization.IdentityNormalizer;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ResendVerificationDTO(
        @NotBlank
        @Email
        @Size(max = 254)
        String email
) {
    public ResendVerificationDTO {
        email = IdentityNormalizer.normalizeEmail(email);
    }
}
