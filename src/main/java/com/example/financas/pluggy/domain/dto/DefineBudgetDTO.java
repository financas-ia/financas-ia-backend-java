package com.example.financas.pluggy.domain.dto;

import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.util.UUID;

public record DefineBudgetDTO (
        UUID id,
        @NotNull
        BigDecimal budget
){
}