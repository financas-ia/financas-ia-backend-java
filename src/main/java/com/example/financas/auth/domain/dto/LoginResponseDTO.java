package com.example.financas.auth.domain.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

public record LoginResponseDTO(
        // O JSON mantem o nome antigo "acessToken" (grafia errada) por compatibilidade com o front (D7);
        // o nome interno ja e accessToken.
        // O JWT leva a claim "role" ("ADMIN" ou "USER") apenas para a interface; a autorizacao usa o banco.
        @Schema(description = "JWT de acesso. A claim \"role\" (\"ADMIN\" ou \"USER\") serve apenas para a interface; "
                + "o servidor não a usa para autorizar.")
        @NotBlank
        @JsonProperty("acessToken")
        String accessToken,

        @NotBlank
        String refreshToken
) {
}
