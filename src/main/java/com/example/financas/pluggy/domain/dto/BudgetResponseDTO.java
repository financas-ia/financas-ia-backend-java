package com.example.financas.pluggy.domain.dto;

import com.example.financas.pluggy.domain.entity.Budget;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record BudgetResponseDTO(
        UUID id,
        BigDecimal monthBudget,
        BigDecimal monthForecast,
        BigDecimal monthExpenses,
        BigDecimal expectedReturn,
        String monthYear,
        Instant createdAt,
        Instant updatedAt
) {
    public BudgetResponseDTO (Budget budget) {
        this (budget.getId(), budget.getMonthBudget(), budget.getMonthForecast(), budget.getMonthExpenses(), budget.getExpectedReturns(), budget.getMonthYear(), budget.getCreatedAt(), budget.getUpdatedAt());
    }
}
