package com.example.financas.pluggy.service.forecast;

import java.time.YearMonth;
import java.util.Optional;

/** Estrategia de previsao de gastos (ADR-007); a implementacao atual e Java puro. */
public interface ForecastProvider {

    /** Vazio quando nao ha historico fechado suficiente ou despesas na janela. */
    Optional<ForecastResult> forecast(ExpenseHistory history, YearMonth target);
}
