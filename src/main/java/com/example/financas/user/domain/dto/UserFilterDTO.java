package com.example.financas.user.domain.dto;

import com.example.financas.shared.normalization.IdentityNormalizer;
import com.example.financas.user.domain.enums.RoleUser;
import java.time.LocalDate;
import java.util.UUID;

public record UserFilterDTO(
        UUID userId,
        String email,
        String cpf,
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
