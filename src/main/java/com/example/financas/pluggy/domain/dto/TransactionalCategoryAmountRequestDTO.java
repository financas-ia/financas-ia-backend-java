package com.example.financas.pluggy.domain.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.time.OffsetDateTime;
import java.util.List;

public record TransactionalCategoryAmountRequestDTO (
        @NotEmpty
        List<String> category,
        @NotNull
        OffsetDateTime startDate,
        @NotNull
        OffsetDateTime endDate
){

}
