package com.example.financas.category.domain.dto;

import com.example.financas.category.domain.entity.CategoryKind;
import com.example.financas.pluggy.domain.entity.TransactionType;

import java.util.UUID;

/** Regra automatica com o que a sincronizacao precisa da categoria. */
public record AutoCategoryRuleDTO(UUID userId, String descriptionKey, TransactionType type, UUID categoryId,
                                  CategoryKind categoryKind) {
}
