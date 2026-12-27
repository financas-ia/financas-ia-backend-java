package com.example.financas.investment.domain.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** {@code updatedAt} e a sincronizacao mais recente; nulo com a carteira vazia. */
public record InvestmentSummaryDTO(BigDecimal total, Instant updatedAt, List<TypeAmount> byType) {

    public record TypeAmount(String type, BigDecimal amount, BigDecimal percent) {
    }
}
