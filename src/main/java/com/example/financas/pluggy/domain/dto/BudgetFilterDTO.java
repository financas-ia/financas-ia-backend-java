package com.example.financas.pluggy.domain.dto;

import java.math.BigDecimal;
import java.util.UUID;

public record BudgetFilterDTO(
        UUID userId,
        BigDecimal minMonthBudget,
        BigDecimal maxMonthBudget,
        BigDecimal minMonthForecast,
        BigDecimal maxMonthForecast,
        BigDecimal minMonthExpenses,
        BigDecimal maxMonthExpenses,
        String monthYear
) {
}
