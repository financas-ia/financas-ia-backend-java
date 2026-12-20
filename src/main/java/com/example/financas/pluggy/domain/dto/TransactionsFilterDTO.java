package com.example.financas.pluggy.domain.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

public record TransactionsFilterDTO(
        UUID accountId,
        String pluggyTransactionsId,
        String description,
        String type,
        String category,
        BigDecimal amount,
        BigDecimal minAmount,
        BigDecimal maxAmount,
        OffsetDateTime startDate,
        OffsetDateTime endDate
) {
}
