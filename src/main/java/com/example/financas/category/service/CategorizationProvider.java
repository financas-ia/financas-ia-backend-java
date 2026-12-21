package com.example.financas.category.service;

import com.example.financas.pluggy.domain.entity.TransactionType;

import java.util.Optional;
import java.util.UUID;

/** Estrategia de categorizacao (ADR-007): regra aprendida primeiro, IA depois. Vazio = sem sugestao. */
public interface CategorizationProvider {

    Optional<CategorySuggestion> suggest(UUID userId, String description, TransactionType type);
}
