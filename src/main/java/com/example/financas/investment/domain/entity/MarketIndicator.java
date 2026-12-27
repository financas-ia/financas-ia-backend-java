package com.example.financas.investment.domain.entity;

import com.example.financas.investment.domain.enums.IndicatorCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/** Ultimo valor conhecido de cada indicador. Sem dado de usuario: a aplicacao le, so o sistema grava. */
@Entity
@Table(name = "market_indicator")
@Getter
@NoArgsConstructor
@AllArgsConstructor
public class MarketIndicator {

    @Id
    @Enumerated(EnumType.STRING)
    @Column(length = 30)
    private IndicatorCode code;

    @Column(nullable = false)
    private int series;

    @Column(name = "\"value\"", nullable = false, precision = 19, scale = 6)
    private BigDecimal value;

    /** Data da serie, limitada ao dia da consulta (a 432 devolve data futura). */
    @Column(name = "reference_date", nullable = false)
    private LocalDate referenceDate;

    @Column(name = "fetched_at", nullable = false)
    private Instant fetchedAt;
}
