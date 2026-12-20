package com.example.financas.pluggy.domain.dto;

import com.example.financas.pluggy.domain.entity.TransactionType;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/** Lancamento manual: {@code amount} sempre positivo; o sinal gravado vem de {@code type} (DEBIT = negativo). */
public record CreateTransactionDTO(
        @NotBlank @Size(max = 255) String description,
        @NotNull @DecimalMin(value = "0.00", inclusive = false) @Digits(integer = 13, fraction = 2) BigDecimal amount,
        @NotNull TransactionType type,
        @NotNull OffsetDateTime date,
        @NotNull UUID categoryId
) {
}
