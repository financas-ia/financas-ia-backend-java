package com.example.financas.category.domain.dto;

import com.example.financas.category.domain.entity.CategoryKind;

public record CategoryFilterDTO(
        CategoryKind kind,
        Boolean active
) {
}
