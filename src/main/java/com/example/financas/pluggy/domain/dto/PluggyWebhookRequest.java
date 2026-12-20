package com.example.financas.pluggy.domain.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Corpo do webhook da Pluggy. {@code event} chega como texto (ex.: {@code item/updated}) para que um evento novo
 * da Pluggy nao quebre a desserializacao; o service converte para o enum e ignora os desconhecidos.
 */
public record PluggyWebhookRequest(
        @Size(max = 100) String eventId,
        @NotBlank @Size(max = 100) String event,
        @Size(max = 100) String itemId
) {
}
