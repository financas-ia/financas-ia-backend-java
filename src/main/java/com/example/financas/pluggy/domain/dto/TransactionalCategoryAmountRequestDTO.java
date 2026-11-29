package com.example.financas.pluggy.domain.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public record TransactionalCategoryAmountRequestDTO (
        UUID userId,
        @NotBlank
        List<String> category,
        OffsetDateTime startDate,
        OffsetDateTime endDate
){

}
