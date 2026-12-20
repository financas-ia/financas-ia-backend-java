package com.example.financas.user.domain.dto;

import java.time.LocalDate;
import com.example.financas.shared.normalization.IdentityNormalizer;
import jakarta.validation.constraints.*;
import org.hibernate.validator.constraints.br.CPF;

public record CreateUserDTO (
        @NotBlank(message = "Email não pode ser nulo ou vazio")
        @Email(message = "Email inválido")
        @Size(max = 254, message = "Email deve ter no máximo 254 caracteres")
        String email,

        @NotBlank(message = "CPF não pode ser nulo ou vazio")
        @CPF(message = "CPF inválido")
        String cpf,

        @NotBlank(message = "Nome não pode ser nulo ou vazio")
        @Size(max = 120, message = "Nome deve ter no máximo 120 caracteres")
        String name,

        @NotBlank
        @Pattern(
                regexp = "^(?=.*[A-Za-z])(?=.*\\d)[\\x21-\\x7E]{8,72}$",
                message = "A senha deve ter de 8 a 72 caracteres ASCII imprimiveis (simbolos permitidos, sem espacos), com pelo menos uma letra e um numero"
        )
        String password,

        @NotNull(message = "Data de nascimento não pode ser nula")
        LocalDate dateOfBirth,

        @NotBlank(message = "Telefone não pode ser nulo ou vazio")
        @Pattern(regexp = "^\\+?[0-9]{10,15}$", message = "Telefone inválido: use de 10 a 15 digitos")
        String phoneNumber
) {
    public CreateUserDTO {
        email = IdentityNormalizer.normalizeEmail(email);
        cpf = IdentityNormalizer.normalizeCpf(cpf);
    }
}
