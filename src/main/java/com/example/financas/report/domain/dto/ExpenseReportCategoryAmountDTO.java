package com.example.financas.report.domain.dto;

import java.math.BigDecimal;
import java.util.UUID;

/** Soma dos lancamentos de uma categoria no periodo do relatorio. */
public record ExpenseReportCategoryAmountDTO(UUID categoryId, BigDecimal total) {
}
