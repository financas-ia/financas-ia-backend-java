package com.example.financas.report.domain.dto;

import java.math.BigDecimal;

/** Totais calculados agora, para comparar com o fechamento salvo; {@code monthBudget} nulo quando nao ha meta. */
public record ExpenseReportTotalsDTO(
        BigDecimal totalExpenses,
        BigDecimal totalIncome,
        BigDecimal balance,
        BigDecimal monthBudget
) {
}
