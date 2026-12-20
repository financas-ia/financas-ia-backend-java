package com.example.financas.pluggy.service.forecast;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.Map;
import java.util.UUID;

/**
 * Serie historica de despesas de um usuario (valores positivos). Meses ausentes nos mapas valem zero.
 *
 * @param firstMonth     mes do primeiro lancamento do usuario (meses anteriores nao entram no calculo)
 * @param lastClosedMonth ultimo mes fechado (anterior ao mes corrente)
 */
public record ExpenseHistory(
        YearMonth firstMonth,
        YearMonth lastClosedMonth,
        Map<YearMonth, BigDecimal> total,
        Map<UUID, Map<YearMonth, BigDecimal>> byCategory) {
}
