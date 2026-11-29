package com.example.financas.pluggy.domain.dto;


import java.math.BigDecimal;

public record TransactionalCategoryAmountDTO(
        String category,
        BigDecimal SUM,
        BigDecimal AVG
) {
    public TransactionalCategoryAmountDTO(String category, BigDecimal SUM) {
        this(category, SUM, null);
    }
}
