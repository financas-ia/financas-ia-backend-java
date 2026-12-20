package com.example.financas.pluggy.domain.dto;

import com.example.financas.pluggy.domain.entity.Transactions;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

public record TransactionsResponseDTO(
        UUID id,
        String pluggyTransactionsId,
        String description,
        BigDecimal amount,
        OffsetDateTime date,
        String category,
        String type,
        String MonthYear
) {

    public TransactionsResponseDTO(Transactions transaction) {
        this(transaction.getId(), transaction.getPluggyTransactionsId(), transaction.getDescription(), transaction.getAmount(), transaction.getDate(), categoryName(transaction), transaction.getType(), transaction.getMonthYear());
    }

    /** Contrato legado: nome da categoria como texto; lancamento manual (sem texto) usa o nome da Category. */
    private static String categoryName(Transactions transaction) {
        if (transaction.getCategory() != null) {
            return transaction.getCategory();
        }
        return transaction.getCategoryRef() != null ? transaction.getCategoryRef().getName() : null;
    }
}
