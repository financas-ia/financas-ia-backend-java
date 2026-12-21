package com.example.financas.ia.domain.dto;

import com.example.financas.ia.domain.Ia;
import com.example.financas.ia.domain.IaSource;

import java.time.Instant;
import java.util.UUID;

public record InsightResponseDTO(UUID id, String monthYear, String insight, IaSource source, Instant createdAt) {

    public InsightResponseDTO(Ia ia) {
        this(ia.getId(), ia.getMonthYear(), ia.getInsight(), ia.getSource(), ia.getCreatedAt());
    }
}
