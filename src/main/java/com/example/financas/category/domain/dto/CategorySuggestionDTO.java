package com.example.financas.category.domain.dto;

import com.example.financas.category.service.CategorySuggestion;

import java.util.UUID;

public record CategorySuggestionDTO(UUID categoryId, String categoryName, CategorySuggestion.Source source) {

    public CategorySuggestionDTO(CategorySuggestion suggestion) {
        this(suggestion.categoryId(), suggestion.categoryName(), suggestion.source());
    }
}
