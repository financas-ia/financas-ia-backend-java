package com.example.financas.investment.client;

import com.example.financas.investment.domain.enums.IndicatorCode;

import java.math.BigDecimal;
import java.time.LocalDate;

public interface EconomicIndicatorProvider {

    /** Valor mais recente da serie. Lanca {@link RuntimeException} se a fonte falhar ou responder algo inesperado. */
    Observation latest(IndicatorCode code);

    record Observation(BigDecimal value, LocalDate date) {
    }
}
