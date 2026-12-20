package com.example.financas.pluggy.service.forecast;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Media movel ponderada dos ultimos meses fechados (peso maior para o mais recente: janela, janela-1, ..., 1)
 * misturada com o mesmo mes do ano anterior: {@code base*(1-w) + S*w}. Arredonda so no fim.
 */
@Service
public class WeightedMovingAverageForecastProvider implements ForecastProvider {

    static final String METHOD = "WMA";
    static final String METHOD_SEASONAL = "WMA_SEASONAL";
    private static final MathContext MC = MathContext.DECIMAL128;

    private final int windowMonths;
    private final BigDecimal seasonalWeight;

    public WeightedMovingAverageForecastProvider(
            @Value("${financas.forecast.window-months:6}") int windowMonths,
            @Value("${financas.forecast.seasonal-weight:0.20}") BigDecimal seasonalWeight) {
        if (windowMonths < 1 || windowMonths > 12) {
            throw new IllegalArgumentException("financas.forecast.window-months deve estar entre 1 e 12");
        }
        if (seasonalWeight.signum() < 0 || seasonalWeight.compareTo(BigDecimal.ONE) > 0) {
            throw new IllegalArgumentException("financas.forecast.seasonal-weight deve estar entre 0 e 1");
        }
        this.windowMonths = windowMonths;
        this.seasonalWeight = seasonalWeight;
    }

    @Override
    public Optional<ForecastResult> forecast(ExpenseHistory history, YearMonth target) {
        if (history == null || history.firstMonth() == null) {
            return Optional.empty();
        }
        // meses da janela (peso = janela - distancia + 1) que existem no historico e ja estao fechados
        Map<YearMonth, BigDecimal> weights = new LinkedHashMap<>();
        for (int i = 1; i <= windowMonths; i++) {
            YearMonth month = target.minusMonths(i);
            if (isUsable(month, history)) {
                weights.put(month, BigDecimal.valueOf(windowMonths - i + 1L));
            }
        }
        if (weights.isEmpty() || !hasSpend(history.total(), weights.keySet())) {
            return Optional.empty();
        }
        YearMonth seasonalMonth = target.minusMonths(12);
        boolean seasonal = isUsable(seasonalMonth, history);

        ForecastResult.Line total = line(history.total(), weights, seasonal ? seasonalMonth : null);
        Map<UUID, ForecastResult.Line> byCategory = new HashMap<>();
        history.byCategory().forEach((categoryId, series) -> {
            if (hasSpend(series, weights.keySet())) {
                byCategory.put(categoryId, line(series, weights, seasonal ? seasonalMonth : null));
            }
        });
        return Optional.of(new ForecastResult(weights.size(), total, byCategory));
    }

    private static boolean isUsable(YearMonth month, ExpenseHistory h) {
        return !month.isBefore(h.firstMonth()) && !month.isAfter(h.lastClosedMonth());
    }

    private static boolean hasSpend(Map<YearMonth, BigDecimal> series, Iterable<YearMonth> months) {
        for (YearMonth m : months) {
            BigDecimal v = series.get(m);
            if (v != null && v.signum() > 0) {
                return true;
            }
        }
        return false;
    }

    private ForecastResult.Line line(Map<YearMonth, BigDecimal> series, Map<YearMonth, BigDecimal> weights,
                                     YearMonth seasonalMonth) {
        BigDecimal weighted = BigDecimal.ZERO;
        BigDecimal sumWeights = BigDecimal.ZERO;
        for (Map.Entry<YearMonth, BigDecimal> e : weights.entrySet()) {
            sumWeights = sumWeights.add(e.getValue());
            weighted = weighted.add(e.getValue().multiply(series.getOrDefault(e.getKey(), BigDecimal.ZERO)));
        }
        BigDecimal predicted = weighted.divide(sumWeights, MC);
        String method = METHOD;
        if (seasonalMonth != null) {
            BigDecimal last = series.getOrDefault(seasonalMonth, BigDecimal.ZERO);
            predicted = predicted.multiply(BigDecimal.ONE.subtract(seasonalWeight)).add(last.multiply(seasonalWeight));
            method = METHOD_SEASONAL;
        }
        return new ForecastResult.Line(predicted.max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP), method);
    }
}
