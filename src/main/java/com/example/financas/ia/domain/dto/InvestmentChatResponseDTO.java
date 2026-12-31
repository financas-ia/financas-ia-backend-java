package com.example.financas.ia.domain.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/** Resposta do agente de investimentos. {@code assets} so sai no JSON quando ha ativo a mostrar. */
public record InvestmentChatResponseDTO(
        String reply,
        @Schema(description = "Ativos do catálogo citados na pergunta atual, no máximo 3; ausente quando não há nenhum. "
                + "Não vem em pergunta que só continua a conversa sobre um ativo", nullable = true)
        @JsonInclude(JsonInclude.Include.NON_EMPTY) List<CitedAssetDTO> assets) {
}
