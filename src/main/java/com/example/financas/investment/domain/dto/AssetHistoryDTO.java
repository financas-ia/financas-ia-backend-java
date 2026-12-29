package com.example.financas.investment.domain.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** {@code fetchedAt} nulo: historico nunca obtido. */
public record AssetHistoryDTO(String code, Status status, List<Point> points, Instant fetchedAt, String source) {

    public enum Status {
        /** Ha pontos, mesmo que antigos. */
        READY,
        /** Sem pontos, com a busca em andamento: consultar de novo em alguns segundos. */
        PENDING,
        /** Sem pontos e sem como buscar agora. */
        UNAVAILABLE
    }

    public record Point(LocalDate date, BigDecimal close) {
    }
}
