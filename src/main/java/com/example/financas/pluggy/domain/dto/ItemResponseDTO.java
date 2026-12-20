package com.example.financas.pluggy.domain.dto;

import com.example.financas.pluggy.domain.entity.Item;

import java.time.Instant;
import java.util.UUID;

/** Conexao bancaria do usuario. {@code status} e {@code DISCONNECTED} quando o usuario desconectou o item. */
public record ItemResponseDTO(
        UUID id,
        String status,
        String institutionName,
        String institutionImageUrl,
        Instant lastSyncedAt,
        Instant disconnectedAt
) {
    public static final String DISCONNECTED = "DISCONNECTED";
    public static final String DISCONNECT_PENDING = "DISCONNECT_PENDING";

    public ItemResponseDTO(Item item) {
        this(item.getId(),
                statusOf(item),
                item.getInstitutionName(),
                item.getInstitutionImageUrl(),
                item.getLastSyncedAt(),
                item.getDisconnectedAt());
    }

    private static String statusOf(Item item) {
        if (item.getDisconnectedAt() != null) {
            return DISCONNECTED;
        }
        if (item.getDisconnectPendingAt() != null) {
            return DISCONNECT_PENDING;
        }
        return item.getStatus() == null ? null : item.getStatus().name();
    }
}
