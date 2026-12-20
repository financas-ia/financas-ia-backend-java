package com.example.financas.pluggy.domain.dto;

import com.example.financas.pluggy.domain.entity.TransactionType;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/** Campos nulos nao mudam. Em transacao PLUGGY so {@code categoryId} e aceito. */
public record UpdateTransactionDTO(
        @Size(max = 255) String description,
        @DecimalMin(value = "0.00", inclusive = false) @Digits(integer = 13, fraction = 2) BigDecimal amount,
        TransactionType type,
        OffsetDateTime date,
        UUID categoryId
) {
}
