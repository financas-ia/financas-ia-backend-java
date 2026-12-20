package com.example.financas.pluggy.domain.dto;

import jakarta.validation.constraints.NotNull;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public record TransactionalCategoryAmountRequestDTO (
        /** Nomes de categoria (contrato legado); casam com Category visivel ao usuario, sem diferenciar maiusculas. */
        List<String> category,
        /** Ids de Category; categoria de outro usuario ou inexistente retorna 404. */
        List<UUID> categoryId,
        @NotNull
        OffsetDateTime startDate,
        @NotNull
        OffsetDateTime endDate
){

}
