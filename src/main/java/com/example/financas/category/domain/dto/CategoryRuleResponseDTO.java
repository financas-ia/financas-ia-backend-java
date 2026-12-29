package com.example.financas.category.domain.dto;

import com.example.financas.category.domain.entity.Category;
import com.example.financas.category.domain.entity.CategoryRule;
import com.example.financas.pluggy.domain.entity.TransactionType;

import java.util.UUID;

/**
 * Regra do usuario. {@code description} e a descricao normalizada; {@code type} so existe na regra automatica
 * ({@code auto}); {@code conflict} indica que o usuario divergiu dela. Com {@code categoryActive} falso a regra e
 * ignorada ate a categoria voltar a valer.
 */
public record CategoryRuleResponseDTO(UUID id, String description, UUID categoryId, String categoryName,
                                      TransactionType type, boolean auto, boolean conflict,
                                      boolean categoryActive) {

    public CategoryRuleResponseDTO(CategoryRule rule, Category category) {
        this(rule.getId(), rule.getDescriptionKey(), rule.getCategoryId(),
                category == null ? null : category.getName(), rule.getAutoType(), rule.getAutoType() != null,
                rule.getConflictAt() != null, category != null && category.isActive());
    }
}
