package com.example.financas.investment.service;

import com.example.financas.investment.domain.entity.AssetQuote;
import com.example.financas.investment.domain.entity.InvestmentAsset;
import com.example.financas.investment.domain.enums.AssetClass;
import com.example.financas.investment.domain.enums.AssetsStatus;
import com.example.financas.investment.domain.enums.RiskProfile;
import com.example.financas.investment.repository.AssetQuoteRepository;
import com.example.financas.investment.repository.InvestmentAssetRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AssetCandidateSelectorTest {

    private static final Instant NOW = Instant.parse("2026-03-10T12:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 3, 10);

    private final InvestmentAssetRepository assets = mock(InvestmentAssetRepository.class);
    private final AssetQuoteRepository quotes = mock(AssetQuoteRepository.class);
    private final AssetCandidateSelector selector = new AssetCandidateSelector(assets, quotes, Clock.fixed(NOW, ZoneOffset.UTC));

    @BeforeEach
    void setUp() {
        when(assets.findByActiveTrueOrderByCodeAsc()).thenReturn(List.of(
                new InvestmentAsset("MODE3", "m", AssetClass.EQUITIES, RiskProfile.MODERATE, true),
                new InvestmentAsset("AGRE3", "a", AssetClass.EQUITIES, RiskProfile.AGGRESSIVE, true),
                new InvestmentAsset("FIIS11", "f", AssetClass.REAL_ESTATE_FUNDS, RiskProfile.MODERATE, true)));
        quoted(quote("MODE3", 5), quote("AGRE3", 0), quote("FIIS11", 0));
    }

    private static AssetQuote quote(String code, int daysAgo) {
        return new AssetQuote(code, BigDecimal.TEN, TODAY.minusDays(daysAgo), "x", NOW);
    }

    /** Como o banco: devolve so os codigos pedidos. */
    private void quoted(AssetQuote... stored) {
        doAnswer(i -> {
            List<String> codes = i.getArgument(0);
            return List.of(stored).stream().filter(q -> codes.contains(q.getAssetCode())).toList();
        }).when(quotes).findAllById(any());
    }

    @Test
    void select_filtersByClassAndProfile() {
        var selection = selector.select(RiskProfile.MODERATE, List.of(AssetClass.EQUITIES));

        assertThat(selection.status()).isEqualTo(AssetsStatus.AVAILABLE);
        assertThat(selection.candidates()).extracting(c -> c.asset().getCode()).containsExactly("MODE3");
        assertThat(selection.staleQuotes()).isFalse();
    }

    @Test
    void select_quoteOlderThanFiveDays_isLeftOut() {
        quoted(quote("MODE3", 6), quote("FIIS11", 0));

        var selection = selector.select(RiskProfile.MODERATE, List.of(AssetClass.EQUITIES, AssetClass.REAL_ESTATE_FUNDS));

        assertThat(selection.candidates()).extracting(c -> c.asset().getCode()).containsExactly("FIIS11");
        assertThat(selection.staleQuotes()).isTrue();
    }

    @Test
    void select_noQuotes_reportsUnavailable() {
        quoted();

        assertThat(selector.select(RiskProfile.AGGRESSIVE, List.of(AssetClass.EQUITIES)).status())
                .isEqualTo(AssetsStatus.QUOTES_UNAVAILABLE);
    }

    @Test
    void select_onlyFixedIncome_hasNoEligibleAsset() {
        assertThat(selector.select(RiskProfile.CONSERVATIVE, List.of(AssetClass.FIXED_INCOME)).status())
                .isEqualTo(AssetsStatus.NO_ELIGIBLE_ASSET);
    }
}
