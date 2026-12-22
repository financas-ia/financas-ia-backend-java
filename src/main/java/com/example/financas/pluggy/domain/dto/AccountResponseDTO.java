package com.example.financas.pluggy.domain.dto;

import com.example.financas.pluggy.domain.entity.AccountEntity;
import com.fasterxml.jackson.annotation.JsonProperty;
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

        String institutionImageUrl
) {
    public AccountResponseDTO(AccountEntity data) {
        this (data.getId(), data.getPluggyAccountId(), data.getType(), data.getSubtype(), data.getNumber(), data.getBalance(), data.getCurrencyCode(), data.getName(),
                data.getItem().getInstitutionName(), data.getItem().getInstitutionImageUrl());
    }
}
