package com.example.financas.pluggy.service.forecast;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class WeightedMovingAverageForecastProviderTest {

    private static final YearMonth TARGET = YearMonth.of(2026, 7);
    private static final YearMonth LAST_CLOSED = YearMonth.of(2026, 6);

    private final WeightedMovingAverageForecastProvider provider =
            new WeightedMovingAverageForecastProvider(6, new BigDecimal("0.20"));

    /** values: do mais antigo ao mais recente, terminando em jun/2026. */
    private static Map<YearMonth, BigDecimal> series(double... values) {
        Map<YearMonth, BigDecimal> map = new HashMap<>();
        for (int i = 0; i < values.length; i++) {
            map.put(LAST_CLOSED.minusMonths(values.length - 1L - i), BigDecimal.valueOf(values[i]));
        }
        return map;
    }

    private static ExpenseHistory history(YearMonth first, Map<YearMonth, BigDecimal> total) {
        return new ExpenseHistory(first, LAST_CLOSED, total, Map.of());
    }

    @Test
    void forecast_sixMonthsOf1000NoPreviousYear_returns1000() {
        var h = history(YearMonth.of(2026, 1), series(1000, 1000, 1000, 1000, 1000, 1000));

        ForecastResult r = provider.forecast(h, TARGET).orElseThrow();

        assertThat(r.total().amount()).isEqualByComparingTo("1000.00");
        assertThat(r.total().method()).isEqualTo("WMA");
        assertThat(r.historyMonths()).isEqualTo(6);
    }

    @Test
    void forecast_sixMonthsOf1000AndPreviousYear1000_returns1000() {
        Map<YearMonth, BigDecimal> total = series(1000, 1000, 1000, 1000, 1000, 1000);
        total.put(TARGET.minusMonths(12), new BigDecimal("1000"));
        var h = history(YearMonth.of(2025, 1), total);

        ForecastResult r = provider.forecast(h, TARGET).orElseThrow();

        assertThat(r.total().amount()).isEqualByComparingTo("1000.00");
        assertThat(r.total().method()).isEqualTo("WMA_SEASONAL");
    }

    @Test
    void forecast_knownSeriesNoPreviousYear_returnsWeightedAverage() {
        var h = history(YearMonth.of(2026, 1), series(100, 200, 300, 400, 500, 600));

        assertThat(provider.forecast(h, TARGET).orElseThrow().total().amount()).isEqualByComparingTo("433.33");
    }

    @Test
    void forecast_knownSeriesWithPreviousYear_roundsOnlyAtTheEnd() {
        Map<YearMonth, BigDecimal> total = series(100, 200, 300, 400, 500, 600);
        total.put(TARGET.minusMonths(12), new BigDecimal("1000"));
        var h = history(YearMonth.of(2025, 1), total);

        // 9100/21*0.8 + 1000*0.2 = 546.666... (aritmetica exata: 600*6+500*5+400*4+300*3+200*2+100 = 9100)
        assertThat(provider.forecast(h, TARGET).orElseThrow().total().amount()).isEqualByComparingTo("546.67");
    }

    @Test
    void forecast_threeMonthsOfHistory_usesOnlyThemWithRenormalizedWeights() {
        // abr, mai, jun = 100, 200, 300 com pesos 4, 5, 6 (por distancia) -> (400+1000+1800)/15 = 213.33
        var h = history(YearMonth.of(2026, 4), series(100, 200, 300));

        ForecastResult r = provider.forecast(h, TARGET).orElseThrow();

        assertThat(r.total().amount()).isEqualByComparingTo("213.33");
        assertThat(r.historyMonths()).isEqualTo(3);
    }

    @Test
    void forecast_monthWithoutSpendInsideHistory_countsAsZero() {
        // so jun = 600; jan..mai dentro do historico sem gasto: 600*6/21 = 171.43
        Map<YearMonth, BigDecimal> total = new HashMap<>();
        total.put(LAST_CLOSED, new BigDecimal("600"));
        var h = history(YearMonth.of(2026, 1), total);

        assertThat(provider.forecast(h, TARGET).orElseThrow().total().amount()).isEqualByComparingTo("171.43");
    }

    @Test
    void forecast_previousYearInsideHistoryWithoutSpend_countsAsZero() {
        Map<YearMonth, BigDecimal> total = series(1000, 1000, 1000, 1000, 1000, 1000);
        var h = history(YearMonth.of(2025, 1), total);

        // 1000*0.8 + 0*0.2
        assertThat(provider.forecast(h, TARGET).orElseThrow().total().amount()).isEqualByComparingTo("800.00");
    }

    @Test
    void forecast_firstTransactionInCurrentMonth_returnsEmpty() {
        var h = history(YearMonth.of(2026, 7), Map.of());

        assertThat(provider.forecast(h, TARGET)).isEmpty();
    }

    @Test
    void forecast_noTransactionsAtAll_returnsEmpty() {
        assertThat(provider.forecast(history(null, Map.of()), TARGET)).isEmpty();
    }

    @Test
    void forecast_historyWithoutExpensesInWindow_returnsEmpty() {
        assertThat(provider.forecast(history(YearMonth.of(2026, 1), Map.of()), TARGET)).isEmpty();
    }

    @Test
    void forecast_openMonthIsIgnoredWhenTargetIsTwoMonthsAhead() {
        // alvo ago/2026: jul (aberto) nao entra; janela = fev..jul, so fev..jun contam
        Map<YearMonth, BigDecimal> total = series(100, 100, 100, 100, 100);
        total.put(YearMonth.of(2026, 7), new BigDecimal("99999"));
        var h = history(YearMonth.of(2026, 1), total);

        ForecastResult r = provider.forecast(h, YearMonth.of(2026, 8)).orElseThrow();

        assertThat(r.total().amount()).isEqualByComparingTo("100.00");
        assertThat(r.historyMonths()).isEqualTo(5);
    }

    @Test
    void forecast_byCategory_onlyCategoriesWithSpendInWindow() {
        UUID food = UUID.randomUUID();
        UUID old = UUID.randomUUID();
        Map<YearMonth, BigDecimal> oldSeries = new HashMap<>();
        oldSeries.put(TARGET.minusMonths(12), new BigDecimal("500")); // so no ano anterior, fora da janela
        var h = new ExpenseHistory(YearMonth.of(2025, 1), LAST_CLOSED,
                series(1000, 1000, 1000, 1000, 1000, 1000),
                Map.of(food, series(200, 200, 200, 200, 200, 200), old, oldSeries));

        ForecastResult r = provider.forecast(h, TARGET).orElseThrow();

        assertThat(r.byCategory()).containsOnlyKeys(food);
        assertThat(r.byCategory().get(food).amount()).isEqualByComparingTo("160.00");
    }

    @Test
    void forecast_hugeSeasonalWeightNeverNegative_resultNotNegative() {
        var p = new WeightedMovingAverageForecastProvider(6, BigDecimal.ONE);
        var h = history(YearMonth.of(2025, 1), series(100, 100, 100, 100, 100, 100));

        Optional<ForecastResult> r = p.forecast(h, TARGET);

        assertThat(r.orElseThrow().total().amount()).isEqualByComparingTo("0.00");
    }
}
