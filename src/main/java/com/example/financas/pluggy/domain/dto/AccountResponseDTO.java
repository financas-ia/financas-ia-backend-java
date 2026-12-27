package com.example.financas.pluggy.domain.dto;

import com.example.financas.pluggy.domain.entity.AccountEntity;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.util.UUID;

/**
 * O JSON mantem o nome antigo {@code pluggyAcountId} (grafia errada) por compatibilidade com o front; o nome interno
 * ja e {@code pluggyAccountId}.
 */
public record AccountResponseDTO (
        UUID id,

        @JsonProperty("pluggyAcountId")
        String pluggyAccountId,

        String type,

        String subtype,

        String number,

        BigDecimal balance,

        String currencyCode,

        String name,

        String institutionName,

        String institutionImageUrl,

        @Schema(description = "Id interno da conexao da conta, usado em /pluggy/items/{id} (nao e o id da Pluggy)")
        UUID itemId,

        @Schema(description = "Falso quando a conta foi removida, desconectada ou deixou de ser suportada; "
                + "o historico e mantido")
        boolean active
) {
    public AccountResponseDTO(AccountEntity data) {
        this (data.getId(), data.getPluggyAccountId(), data.getType(), data.getSubtype(), data.getNumber(), data.getBalance(), data.getCurrencyCode(), data.getName(),
                data.getItem().getInstitutionName(), data.getItem().getInstitutionImageUrl(),
                data.getItem().getId(), data.isActive());
    }
}
