package com.example.financas.user.domain.dto;

import com.example.financas.shared.normalization.IdentityNormalizer;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

public record UpdateUserDTO(
        @Email(message = "Email inválido")
        @Size(max = 254, message = "Email deve ter no máximo 254 caracteres")
        String email,

        @Pattern(regexp = ".*\\S.*", message = "Nome não pode ser vazio")
        @Size(max = 120, message = "Nome deve ter no máximo 120 caracteres")
        String name,

        @Past(message = "Data de nascimento deve estar no passado")
        LocalDate dateOfBirth,

        @Pattern(regexp = "^\\+?[0-9]{10,15}$", message = "Telefone inválido: use de 10 a 15 digitos")
        String phoneNumber
) {
    public UpdateUserDTO {
        email = IdentityNormalizer.normalizeEmail(email);
    }
}
