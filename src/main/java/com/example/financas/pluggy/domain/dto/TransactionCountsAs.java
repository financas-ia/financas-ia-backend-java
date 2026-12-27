package com.example.financas.pluggy.domain.dto;

/**
 * Em qual total o lancamento entra, pelas mesmas regras do relatorio e do orcamento (ADR-013). {@code EXPENSE} com valor
 * positivo e estorno de cartao, que abate a despesa. {@code NONE}: transferencia entre contas proprias, pagamento de fatura
 * ja coberto pelas compras ou outro credito do cartao.
 */
public enum TransactionCountsAs {
    EXPENSE,
    INCOME,
    NONE
}
