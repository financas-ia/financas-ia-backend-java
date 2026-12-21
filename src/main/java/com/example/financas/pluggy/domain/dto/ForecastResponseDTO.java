package com.example.financas.pluggy.domain.dto;

import com.example.financas.pluggy.domain.entity.Forecast;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** Previsao de gastos do mes: total e por categoria; sem dados suficientes, total nulo e lista vazia. */
public record ForecastResponseDTO(
        @Schema(description = "Mes de referencia (yyyy-MM)", example = "2026-12") String month,
        @Schema(description = "Total previsto em BRL; nulo quando nao ha dados suficientes") BigDecimal total,
        List<CategoryForecast> categories,
        @Schema(description = "true quando o historico nao permite prever") boolean insufficientData) {

    public record CategoryForecast(UUID categoryId, String categoryName, BigDecimal amount) {
    }

    public static ForecastResponseDTO empty(String month) {
        return new ForecastResponseDTO(month, null, List.of(), true);
    }

    public static ForecastResponseDTO of(String month, List<Forecast> rows) {
        BigDecimal total = null;
        List<CategoryForecast> categories = new java.util.ArrayList<>();
        for (Forecast f : rows) {
            if (f.getCategory() == null) {
                total = f.getPredictedAmount();
            } else {
                categories.add(new CategoryForecast(f.getCategory().getId(), f.getCategory().getName(), f.getPredictedAmount()));
            }
        }
        if (total == null) {
            return empty(month);
        }
        categories.sort(java.util.Comparator.comparing(CategoryForecast::amount).reversed());
        return new ForecastResponseDTO(month, total, categories, false);
    }
}
