package com.example.financas.report.domain.dto;

import com.example.financas.report.domain.entity.ExpenseReport;
import com.example.financas.shared.money.MoneyUtil;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.YearMonth;

/** Item do historico de fechamentos, sem categorias e sem comparar com o calculo atual. */
public record ExpenseReportClosingSummaryDTO(
        String month,
        BigDecimal totalExpenses,
        BigDecimal totalIncome,
        BigDecimal balance,
        BigDecimal monthBudget,
        Instant generatedAt,
        Instant revisedAt
) {
    public ExpenseReportClosingSummaryDTO(ExpenseReport report) {
        this(YearMonth.from(report.getReferenceMonth()).toString(),
                MoneyUtil.scale(report.getTotalExpenses()),
                MoneyUtil.scale(report.getTotalIncome()),
                MoneyUtil.scale(report.getTotalIncome().subtract(report.getTotalExpenses())),
                report.getMonthBudget() == null ? null : MoneyUtil.scale(report.getMonthBudget()),
                report.getGeneratedAt(),
                report.getRevisedAt());
    }
}
