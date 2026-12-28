package com.example.financas.report.domain.dto;

import java.math.BigDecimal;
import java.util.UUID;

/** Categoria do relatorio: total positivo e percentual sobre a soma das categorias listadas. */
public record ExpenseReportCategoryDTO(UUID categoryId, String categoryName, BigDecimal total, BigDecimal percentage) {
}
