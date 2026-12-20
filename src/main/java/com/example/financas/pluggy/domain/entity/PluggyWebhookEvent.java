package com.example.financas.pluggy.domain.entity;

import java.util.Locale;
import java.util.Optional;

/** Eventos do webhook da Pluggy tratados pelo produto. Evento fora desta lista e ignorado (200) com log. */
public enum PluggyWebhookEvent {
    ITEM_CREATED, ITEM_UPDATED, ITEM_ERROR, ITEM_LOGIN_SUCCEEDED, ITEM_WAITING_USER_INPUT, ITEM_DELETED,
    TRANSACTIONS_CREATED, TRANSACTIONS_UPDATED, TRANSACTIONS_DELETED;

    /** Aceita {@code item/updated} (formato da Pluggy) e {@code ITEM_UPDATED}. */
    public static Optional<PluggyWebhookEvent> parse(String value) {
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT).replace('/', '_');
        try {
            return Optional.of(valueOf(normalized));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
