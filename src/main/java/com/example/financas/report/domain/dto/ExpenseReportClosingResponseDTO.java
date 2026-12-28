package com.example.financas.report.domain.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Fechamento salvo. {@code revisedAt} nulo se nunca foi revisado; {@code outdated} indica que o calculo atual difere
 * dos valores salvos, e so nesse caso {@code currentTotals} vem preenchido.
 */
public record ExpenseReportClosingResponseDTO(
        String month,
        BigDecimal totalExpenses,
        BigDecimal totalIncome,
        BigDecimal balance,
        BigDecimal monthBudget,
        BigDecimal refundAdjustment,
        BigDecimal transfersTotal,
        BigDecimal investmentsTotal,
        List<ExpenseReportCategoryDTO> expenseCategories,
        List<ExpenseReportCategoryDTO> incomeCategories,
        int ruleVersion,
        Instant generatedAt,
        Instant revisedAt,
        boolean outdated,
        ExpenseReportTotalsDTO currentTotals
) {
}
