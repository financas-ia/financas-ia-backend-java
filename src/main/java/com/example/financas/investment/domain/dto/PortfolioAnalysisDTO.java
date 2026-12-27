package com.example.financas.investment.domain.dto;

import com.example.financas.investment.domain.entity.MarketIndicator;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * Retrato da carteira: so fatos calculados, sem dizer o que fazer. Os percentuais sao sobre o total da carteira, inclusive os
 * de {@code yields}, que cobre apenas a renda fixa. {@code topIssuers} considera so posicoes com emissor informado.
 */
public record PortfolioAnalysisDTO(BigDecimal total, Instant updatedAt, List<Slice> classes, List<Slice> topIssuers,
                                   List<Slice> topPositions, List<Slice> maturities, List<Slice> yields,
                                   List<Indicator> indicators, List<Observation> observations, String disclaimer) {

    /** {@code code} nulo em emissor e posicao, que so tem nome. */
    public record Slice(String code, String label, BigDecimal amount, BigDecimal percent) {
    }

    public record Indicator(String code, String label, BigDecimal value, LocalDate referenceDate, String source) {
        public static final String SOURCE = "Banco Central (SGS)";

        public Indicator(MarketIndicator i) {
            this(i.getCode().name(), i.getCode().label(), i.getValue(), i.getReferenceDate(), SOURCE);
        }
    }

    /** {@code fact} tem so numeros calculados, sem nome de emissor nem de ativo; {@code meaning} e {@code question} sao fixos. */
    public record Observation(Topic code, String title, String fact, String meaning, String question) {
    }

    public enum Topic { CLASSES, LARGEST_ISSUER, LARGEST_POSITION, MATURITIES, YIELDS }
}
