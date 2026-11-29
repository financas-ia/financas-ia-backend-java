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
        this(transaction.getId(), transaction.getPluggyTransactionsId(), transaction.getDescription(), transaction.getAmount(), transaction.getDate(), transaction.getCategory(), transaction.getType(), transaction.getMonthYear());
    }
}
