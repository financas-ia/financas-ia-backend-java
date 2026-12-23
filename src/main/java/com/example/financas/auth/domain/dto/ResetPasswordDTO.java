package com.example.financas.auth.domain.dto;

import com.example.financas.shared.validation.PasswordRules;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record ResetPasswordDTO(
        @NotBlank
        @Pattern(regexp = PasswordRules.REGEXP, message = PasswordRules.MESSAGE)
        String newPassword
) {
}
