package com.example.financas.pluggy.service.forecast;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

/**
 * Resultado do calculo: total e por categoria (so categorias com despesa na janela).
 *
 * @param historyMonths quantidade de meses efetivamente usados na media
 */
public record ForecastResult(int historyMonths, Line total, Map<UUID, Line> byCategory) {

    /** Valor previsto (escala 2) e metodo usado. */
    public record Line(BigDecimal amount, String method) {
    }
}
