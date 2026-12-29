package com.example.financas.pluggy.domain.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

/** Amostras ({@code sampleTransactionId}) dos grupos para os quais se quer sugestao. */
public record UncategorizedSuggestionsRequestDTO(
        @NotEmpty @Size(max = 30) List<@NotNull UUID> sampleTransactionIds
) {
}
