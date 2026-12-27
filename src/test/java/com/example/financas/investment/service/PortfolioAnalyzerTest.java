package com.example.financas.investment.service;

import com.example.financas.investment.domain.dto.PortfolioAnalysisDTO;
import com.example.financas.investment.domain.dto.PortfolioAnalysisDTO.Slice;
import com.example.financas.investment.domain.dto.PortfolioAnalysisDTO.Topic;
import com.example.financas.investment.domain.entity.InvestmentPosition;
import com.example.financas.investment.domain.enums.AssetClass;
import com.example.financas.investment.domain.enums.YieldType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PortfolioAnalyzerTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 3, 10);

    private static InvestmentPosition position(String subtype, String issuer, String balance, LocalDate dueDate) {
        InvestmentPosition p = new InvestmentPosition();
        p.setType("X");
        p.setSubtype(subtype);
        p.setName("Ativo " + subtype);
        p.setIssuer(issuer);
        p.setBalance(new BigDecimal(balance));
        p.setDueDate(dueDate);
        p.setSyncedAt(Instant.parse("2026-03-10T12:00:00Z"));
        return p;
    }

    private static PortfolioAnalysisDTO analyze(InvestmentPosition... positions) {
        return PortfolioAnalyzer.analyze(List.of(positions), List.of(), TODAY);
    }

    private static List<String> text(List<Slice> slices) {
        return slices.stream().map(s -> (s.code() == null ? s.label() : s.code()) + "=" + s.percent()).toList();
    }

    @Test
    void analyze_emptyPortfolio_hasNoObservations() {
        var analysis = analyze();

        assertThat(analysis.total()).isEqualTo("0.00");
        assertThat(analysis.updatedAt()).isNull();
        assertThat(analysis.classes()).isEmpty();
        assertThat(analysis.observations()).isEmpty();
        assertThat(analysis.disclaimer()).contains("Não é recomendação");
    }

    @Test
    void analyze_concentration_groupsByClassAndSameIssuer() {
        var analysis = analyze(position("CDB", "Banco Teste", "500", null), position("LCI", " BANCO  TESTE", "300", null),
                position("STOCK", null, "200", null));

        assertThat(text(analysis.classes())).containsExactly("FIXED_INCOME=80.00", "EQUITIES=20.00");
        assertThat(text(analysis.topIssuers())).containsExactly("Banco Teste=80.00");
        assertThat(text(analysis.topPositions())).containsExactly("Ativo CDB=50.00", "Ativo LCI=30.00", "Ativo STOCK=20.00");
    }

    @Test
    void analyze_maturityBoundaries_followTheBuckets() {
        var analysis = analyze(position("CDB", null, "10", TODAY.minusDays(1)), position("CDB", null, "20", TODAY),
                position("CDB", null, "20", TODAY.plusDays(30)), position("CDB", null, "10", TODAY.plusDays(31)),
                position("CDB", null, "10", TODAY.plusYears(1)), position("CDB", null, "10", TODAY.plusYears(1).plusDays(1)),
                position("CDB", null, "20", null));

        assertThat(text(analysis.maturities())).containsExactly("PAST_DUE=10.00", "UP_TO_30_DAYS=40.00", "UP_TO_1_YEAR=20.00",
                "OVER_1_YEAR=10.00", "NOT_INFORMED=20.00");
    }

    @Test
    void analyze_onlyStocks_hasNoMaturityYieldOrIssuerObservation() {
        assertThat(analyze(position("STOCK", null, "100", null)).observations()).extracting(o -> o.code())
                .containsExactly(Topic.CLASSES, Topic.LARGEST_POSITION);
    }

    @Test
    void analyze_observations_doNotCarryIssuerOrAssetNames() {
        var analysis = analyze(position("CDB", "Banco Sigiloso", "100", TODAY.plusDays(5)));

        assertThat(analysis.observations()).hasSize(5);
        assertThat(analysis.observations().toString()).doesNotContain("Banco Sigiloso").doesNotContain("Ativo CDB");
    }

    @Test
    void yieldType_indexWinsOverFixedRate() {
        assertThat(YieldType.of("IPCA", true)).isEqualTo(YieldType.INFLATION);
        assertThat(YieldType.of("CDI", false)).isEqualTo(YieldType.CDI);
        assertThat(YieldType.of("SELIC", false)).isEqualTo(YieldType.SELIC);
        assertThat(YieldType.of(null, true)).isEqualTo(YieldType.FIXED_RATE);
        assertThat(YieldType.of("OUTRO", true)).isEqualTo(YieldType.NOT_INFORMED);
        assertThat(YieldType.of(null, false)).isEqualTo(YieldType.NOT_INFORMED);
    }

    @Test
    void assetClassMapper_unknownSubtype_isOther() {
        assertThat(AssetClassMapper.map("EQUITY", "ALGO_NOVO")).isEqualTo(AssetClass.OTHER);
        assertThat(AssetClassMapper.map(null, null)).isEqualTo(AssetClass.OTHER);
        assertThat(AssetClassMapper.map("ETF", null)).isEqualTo(AssetClass.EQUITIES);
    }
}
