package com.example.financas.pluggy.domain.dto;

import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

public record DefineBudgetDTO (
        @NotNull
        BigDecimal budget
){
}