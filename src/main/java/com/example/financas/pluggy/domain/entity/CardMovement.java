package com.example.financas.pluggy.domain.entity;

/** Movimento ligado ao cartao de credito que muda o calculo da despesa (ADR-013). */
public enum CardMovement {
    /** Pagamento de fatura debitado de outra conta. */
    BILL_PAYMENT,
    /** Estorno no cartao. */
    REFUND
}
