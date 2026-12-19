package com.example.financas.user.domain.dto;

import com.example.financas.shared.normalization.IdentityNormalizer;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

public record UpdateUserDTO(
        @Email(message = "Email inválido")
        @Size(max = 254, message = "Email deve ter no máximo 254 caracteres")
        String email,

        String name,

        LocalDate dateOfBirth,

        String phoneNumber
) {
    public UpdateUserDTO {
        email = IdentityNormalizer.normalizeEmail(email);
    }
}
