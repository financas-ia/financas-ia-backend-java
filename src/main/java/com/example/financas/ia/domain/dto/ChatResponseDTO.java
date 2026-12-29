package com.example.financas.ia.domain.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;

/** {@code action} so sai no JSON quando existe; o agente de investimentos nunca a envia. */
public record ChatResponseDTO(
        String reply,
        @Schema(description = "Atalho para o aplicativo; ausente quando não se aplica", nullable = true)
        @JsonInclude(JsonInclude.Include.NON_NULL) ChatActionDTO action) {

    public ChatResponseDTO(String reply) {
        this(reply, null);
    }
}
