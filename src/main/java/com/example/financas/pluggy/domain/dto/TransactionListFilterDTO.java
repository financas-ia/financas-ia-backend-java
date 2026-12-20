package com.example.financas.pluggy.domain.dto;

import com.example.financas.pluggy.domain.entity.TransactionSource;
import com.example.financas.pluggy.domain.entity.TransactionType;
import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.format.annotation.DateTimeFormat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Filtros de {@code GET /transactions}; todos opcionais. Nao ha {@code userId}: o dono e sempre o autenticado.
 * Datas no fuso America/Sao_Paulo (limites inclusivos); faixa de valor sobre o valor absoluto (Q9).
 */
public record TransactionListFilterDTO(
        @Schema(description = "Data inicial (inclusiva), yyyy-MM-dd, fuso America/Sao_Paulo")
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
        @Schema(description = "Data final (inclusiva), yyyy-MM-dd, fuso America/Sao_Paulo")
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
        @Schema(description = "Ids de categoria (repetir o parametro); categoria de outro usuario retorna 404")
        List<UUID> categoryId,
        @Schema(description = "DEBIT ou CREDIT") TransactionType type,
        @Schema(description = "MANUAL ou PLUGGY") TransactionSource source,
        @Schema(description = "Conta do usuario") UUID accountId,
        @Schema(description = "Valor absoluto minimo (inclusivo)") BigDecimal minAmount,
        @Schema(description = "Valor absoluto maximo (inclusivo)") BigDecimal maxAmount,
        @Schema(description = "Texto contido na descricao (sem diferenciar maiusculas)") String search
) {
}
