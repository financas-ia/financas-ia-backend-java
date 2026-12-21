package com.example.financas.auth.domain.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;

public record LoginResponseDTO(
        // O JSON mantem o nome antigo "acessToken" (grafia errada) por compatibilidade com o front (D7);
        // o nome interno ja e accessToken.
        @NotBlank
        @JsonProperty("acessToken")
        String accessToken,

        @NotBlank
        String refreshToken
) {
}
