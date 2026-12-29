package com.example.financas.pluggy.domain.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

/** Categorias a aplicar; o total de ids entre todas as atribuicoes tambem e limitado a 500 (no service). */
public record CategorizeRequestDTO(
        @NotEmpty @Size(max = 500) List<@NotNull @Valid Assignment> assignments
) {

    public record Assignment(
            @NotNull UUID categoryId,
            @NotEmpty @Size(max = 500) List<@NotNull UUID> transactionIds
    ) {
    }
}
