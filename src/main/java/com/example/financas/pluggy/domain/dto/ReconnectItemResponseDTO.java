package com.example.financas.pluggy.domain.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/** Dados para o widget da Pluggy abrir no modo de atualizacao ({@code connectToken} e {@code updateItem}). */
public record ReconnectItemResponseDTO(
        @Schema(description = "Connect token de atualizacao do item")
        String accessToken,

        @Schema(description = "Identificador do item na Pluggy, usado como updateItem no widget")
        String pluggyItemId
) {
}
