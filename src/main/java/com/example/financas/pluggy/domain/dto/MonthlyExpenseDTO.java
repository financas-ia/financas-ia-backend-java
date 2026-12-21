package com.example.financas.pluggy.domain.dto;

import java.math.BigDecimal;
import java.util.UUID;

/** Despesa agregada (valor positivo) de um mes ("MM/yyyy") e categoria. */
public record MonthlyExpenseDTO(String monthYear, UUID categoryId, BigDecimal total) {
}
