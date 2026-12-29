package com.example.financas.category.domain.dto;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/** Autorizacao da regra automatica: a descricao e o tipo saem da transacao, nunca do cliente. */
public record AuthorizeCategoryRuleDTO(@NotNull UUID transactionId, @NotNull UUID categoryId) {
}
