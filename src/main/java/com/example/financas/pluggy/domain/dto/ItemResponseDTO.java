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

    public ItemResponseDTO(Item item) {
        this(item.getId(),
                item.getDisconnectedAt() != null ? DISCONNECTED : item.getStatus(),
                item.getInstitutionName(),
                item.getInstitutionImageUrl(),
                item.getLastSyncedAt(),
                item.getDisconnectedAt());
    }
}
