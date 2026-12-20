package com.example.financas.category.domain.dto;

import jakarta.validation.constraints.Size;

/** Campos nulos nao mudam. O tipo ({@code kind}) e imutavel para nao invalidar lancamentos existentes. */
public record UpdateCategoryDTO(
        @Size(max = 100) String name,
        @Size(max = 50) String icon,
        Boolean active
) {
}
