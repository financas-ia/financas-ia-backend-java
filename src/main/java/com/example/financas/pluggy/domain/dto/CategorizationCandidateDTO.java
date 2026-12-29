package com.example.financas.pluggy.domain.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/** Projecao de uma transacao candidata a organizacao; {@code account} e o nome da conta. */
public record CategorizationCandidateDTO(UUID id, OffsetDateTime date, BigDecimal amount, String type,
                                         String description, String account) {
}
