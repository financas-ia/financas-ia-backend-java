package com.example.financas.pluggy.domain.dto;

import java.util.List;
import java.util.UUID;

/** {@code skipped}: ids que ja nao eram candidatos. {@code appliedIds}: so o que mudou nesta chamada. */
public record CategorizeResponseDTO(int applied, int skipped, List<UUID> appliedIds) {
}
