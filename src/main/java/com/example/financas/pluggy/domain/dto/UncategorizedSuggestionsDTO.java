package com.example.financas.pluggy.domain.dto;

import com.example.financas.category.domain.dto.CategorySuggestionDTO;

import java.util.List;
import java.util.UUID;

/** Uma entrada por amostra pedida; {@code suggestion} nulo = sem sugestao. */
public record UncategorizedSuggestionsDTO(List<Item> suggestions, boolean aiAvailable) {

    public record Item(UUID sampleTransactionId, CategorySuggestionDTO suggestion) {
    }
}
