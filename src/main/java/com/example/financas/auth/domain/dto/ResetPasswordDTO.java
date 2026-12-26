package com.example.financas.auth.domain.dto;

import com.example.financas.shared.normalization.IdentityNormalizer;
import com.example.financas.shared.validation.PasswordRules;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record ResetPasswordDTO(
        @NotBlank
        @Email
        @Size(max = 254)
        String email,
        @NotBlank
        @Pattern(regexp = "\\d{6}", message = "deve ter exatamente 6 digitos")
        String code,
        @NotBlank
        @Pattern(regexp = PasswordRules.REGEXP, message = PasswordRules.MESSAGE)
        String newPassword
) {
    public ResetPasswordDTO {
        email = IdentityNormalizer.normalizeEmail(email);
    }
}
