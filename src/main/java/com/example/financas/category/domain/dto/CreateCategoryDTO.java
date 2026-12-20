package com.example.financas.category.domain.dto;

import com.example.financas.category.domain.entity.CategoryKind;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CreateCategoryDTO(
        @NotBlank @Size(max = 100) String name,
        @Size(max = 50) String icon,
        @NotNull CategoryKind kind
) {
}
