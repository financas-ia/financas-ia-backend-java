package com.example.financas.category.domain.dto;

import com.example.financas.category.domain.entity.Category;
import com.example.financas.category.domain.entity.CategoryKind;

import java.util.UUID;

public record CategoryResponseDTO(
        UUID id,
        String name,
        String icon,
        CategoryKind kind,
        boolean active,
        boolean defaultCategory
) {

    public CategoryResponseDTO(Category category) {
        this(category.getId(), category.getName(), category.getIcon(), category.getKind(),
                category.isActive(), category.getOwnerId() == null);
    }
}
