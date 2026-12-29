package com.example.financas.pluggy.domain.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/** Lancamento mostrado para o usuario conferir antes de aplicar; {@code amount} com sinal. */
public record SimilarTransactionDTO(UUID id, OffsetDateTime date, BigDecimal amount, String description,
                                    String account) {

    public SimilarTransactionDTO(CategorizationCandidateDTO c) {
        this(c.id(), c.date(), c.amount(), c.description(), c.account());
    }
}
