package com.example.financas.category.domain.dto;

import com.example.financas.pluggy.domain.entity.TransactionType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/** {@code amount} e opcional e hoje nao e usado (o modelo nunca recebe valor); {@code type} filtra as categorias. */
public record SuggestCategoryRequestDTO(
        @NotBlank @Size(max = 200) String description,
        BigDecimal amount,
        TransactionType type
) {
}
