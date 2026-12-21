package com.example.financas.category.service;

import java.util.UUID;

/** Sugestao de categoria (nunca aplicada): a categoria e de onde veio (regra aprendida ou IA). */
public record CategorySuggestion(UUID categoryId, String categoryName, Source source) {

    public enum Source {
        RULE,
        AI
    }
}
