package com.example.financas.user.domain.dto;

import com.example.financas.shared.normalization.IdentityNormalizer;
import com.example.financas.user.domain.enums.RoleUser;
import io.swagger.v3.oas.annotations.Parameter;
import java.time.LocalDate;
import java.util.UUID;

public record UserFilterDTO(
        UUID userId,
        @Parameter(description = "Trecho do e-mail, sem diferenciar maiúsculas; % e _ são literais")
        String email,
        String cpf,
        @Parameter(description = "Trecho do nome, sem diferenciar maiúsculas; % e _ são literais")
        String name,
        LocalDate minDateOfBirth,
        LocalDate maxDateOfBirth,
        RoleUser role
) {
    public UserFilterDTO {
        email = IdentityNormalizer.normalizeEmail(email);
        cpf = IdentityNormalizer.normalizeCpf(cpf);
    }
}
