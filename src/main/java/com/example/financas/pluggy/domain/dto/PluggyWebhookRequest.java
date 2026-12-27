package com.example.financas.pluggy.domain.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * Corpo do webhook da Pluggy. {@code event} chega como texto (ex.: {@code item/updated}) para que um evento novo
 * da Pluggy nao quebre a desserializacao; o service converte para o enum e ignora os desconhecidos.
 * {@code accountId} e {@code transactionIds} so vem em {@code transactions/deleted}; a Pluggy nao documenta limite de
 * ids.
 */
public record PluggyWebhookRequest(
        @Size(max = 100) String eventId,
        @NotBlank @Size(max = 100) String event,
        @Size(max = 100) String itemId,
        @Size(max = 100) String accountId,
        List<String> transactionIds
) {

    /** Eventos sem ids de lancamentos. */
    public PluggyWebhookRequest(String eventId, String event, String itemId) {
        this(eventId, event, itemId, null, null);
    }
}
