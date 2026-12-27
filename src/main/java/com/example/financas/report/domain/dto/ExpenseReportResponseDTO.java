package com.example.financas.report.domain.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * Resumo mensal de gastos e ganhos. {@code refundAdjustment} (zero ou negativo) e a diferenca entre
 * {@code totalExpenses} e a soma de {@code expenseCategories}; {@code monthBudget} nulo quando nao ha meta.
 */
public record ExpenseReportResponseDTO(
        String month,
        ExpenseReportStatus status,
        boolean hasData,
        BigDecimal totalExpenses,
        BigDecimal totalIncome,
        BigDecimal balance,
        BigDecimal monthBudget,
        BigDecimal refundAdjustment,
        BigDecimal transfersTotal,
        BigDecimal investmentsTotal,
        List<ExpenseReportCategoryDTO> expenseCategories,
        List<ExpenseReportCategoryDTO> incomeCategories
) {
}
