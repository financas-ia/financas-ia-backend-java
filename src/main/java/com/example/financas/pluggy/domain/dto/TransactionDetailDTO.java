package com.example.financas.pluggy.domain.dto;

import com.example.financas.pluggy.domain.entity.TransactionSource;
import com.example.financas.pluggy.domain.entity.Transactions;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/** Transacao do modelo unificado; {@code amount} com sinal (debito negativo). */
public record TransactionDetailDTO(
        UUID id,
        String description,
        BigDecimal amount,
        String type,
        OffsetDateTime date,
        String monthYear,
        TransactionSource source,
        UUID categoryId,
        String categoryName,
        boolean categoryOverridden,
        UUID accountId
) {

    public TransactionDetailDTO(Transactions t, String categoryName) {
        this(t.getId(), t.getDescription(), t.getAmount(), t.getType(), t.getDate(), t.getMonthYear(), t.getSource(),
                t.getCategoryId(), categoryName, t.isCategoryOverridden(),
                t.getAccount() != null ? t.getAccount().getId() : null);
    }
}
