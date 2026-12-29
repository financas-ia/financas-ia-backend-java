package com.example.financas.pluggy.domain.dto;

import com.example.financas.category.domain.dto.CategorySuggestionDTO;
import com.example.financas.category.service.CautionReason;
import com.example.financas.pluggy.domain.entity.TransactionType;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Candidatas com a mesma descricao normalizada e o mesmo tipo. {@code sampleTransactionId} e a mais recente, usada em
 * {@code /transactions/{id}/similar}; {@code totalAmount} e a soma com sinal; {@code suggestion} so vem de regra.
 */
public record UncategorizedGroupDTO(UUID sampleTransactionId, String description, TransactionType type, int count,
                                    BigDecimal totalAmount, OffsetDateTime firstDate, OffsetDateTime lastDate,
                                    CautionReason caution, CategorySuggestionDTO suggestion) {
}
