package com.example.financas.pluggy.domain.dto;

import java.math.BigDecimal;

public record BudgetFilterDTO(
        BigDecimal minMonthBudget,
        BigDecimal maxMonthBudget,
        BigDecimal minMonthForecast,
        BigDecimal maxMonthForecast,
        BigDecimal minMonthExpenses,
        BigDecimal maxMonthExpenses,
        String monthYear
) {
}
