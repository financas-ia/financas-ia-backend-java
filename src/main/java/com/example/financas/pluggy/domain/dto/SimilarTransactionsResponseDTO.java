package com.example.financas.pluggy.domain.dto;

import com.example.financas.category.service.CautionReason;

import java.util.List;

/**
 * Transacoes iguais em "Outros". {@code preselected} falso pede que nada venha marcado; {@code caution} diz o motivo.
 * {@code autoApply} diz se a descricao pode virar regra automatica.
 */
public record SimilarTransactionsResponseDTO(long total, boolean truncated, boolean preselected, CautionReason caution,
                                             List<SimilarTransactionDTO> items, AutoApplyDTO autoApply) {
}
