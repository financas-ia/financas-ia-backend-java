package com.example.financas.investment.service;

import com.example.financas.investment.domain.entity.AssetQuote;
import com.example.financas.investment.domain.entity.InvestmentPosition;
import com.example.financas.investment.repository.AssetQuoteRepository;
import com.example.financas.investment.repository.InvestmentPositionRepository;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PortfolioQuoteServiceTest {

    private static final Instant NOW = Instant.parse("2026-03-10T12:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 3, 10);

    private final InvestmentPositionRepository positions = mock(InvestmentPositionRepository.class);
    private final AssetQuoteRepository quotes = mock(AssetQuoteRepository.class);
    private final QuoteRefreshService refresh = mock(QuoteRefreshService.class);
    private final UUID user = UUID.randomUUID();
    private final PortfolioQuoteService service = new PortfolioQuoteService(positions, quotes, refresh,
            mock(PlatformTransactionManager.class), Clock.fixed(NOW, ZoneOffset.UTC));

    private static InvestmentPosition position(String subtype, String code, String quantity) {
        InvestmentPosition p = new InvestmentPosition();
        p.setType("X");
        p.setSubtype(subtype);
        p.setCode(code);
        p.setName("Nome");
        p.setQuantity(quantity == null ? null : new BigDecimal(quantity));
        return p;
    }

    private void portfolio(InvestmentPosition... list) {
        when(positions.findByUserIdAndDeletedAtIsNullOrderByBalanceDescIdAsc(user)).thenReturn(List.of(list));
    }

    private void quoted(int daysAgo) {
        when(quotes.findAllById(any())).thenReturn(
                List.of(new AssetQuote("PETR4", new BigDecimal("10.50"), TODAY.minusDays(daysAgo), "brapi.dev", NOW)));
    }

    @Test
    void quotes_sameAssetTwice_isSummedWithMarketValue() {
        portfolio(position("STOCK", "PETR4", "2"), position("STOCK", "PETR4", "1.5"));
        quoted(5);

        var result = service.quotes(user);

        assertThat(result.incomplete()).isFalse();
        assertThat(result.quotes()).singleElement().satisfies(q -> {
            assertThat(q.quantity()).isEqualByComparingTo("3.5");
            assertThat(q.marketValue()).isEqualTo("36.75");
            assertThat(q.source()).isEqualTo("brapi.dev");
        });
        verify(refresh, never()).requestRefresh();
    }

    @Test
    void quotes_missingOrOld_areReturnedAndRefreshIsRequested() {
        portfolio(position("STOCK", "PETR4", null), position("REAL_ESTATE_FUND", "HGLG11", "1"));
        quoted(6);

        var result = service.quotes(user);

        assertThat(result.incomplete()).isTrue();
        assertThat(result.quotes()).extracting(q -> q.code() + ":" + q.price() + ":" + q.marketValue())
                .containsExactly("HGLG11:null:null", "PETR4:10.50:null");
        verify(refresh).requestRefresh();
    }

    @Test
    void quotes_onlyFixedIncomeOrUnknownCode_isEmpty() {
        portfolio(position("CDB", "PETR4", "1"), position("STOCK", "12345678000199", "1"), position("STOCK", null, "1"));

        var result = service.quotes(user);

        assertThat(result.quotes()).isEmpty();
        assertThat(result.incomplete()).isFalse();
    }
}
