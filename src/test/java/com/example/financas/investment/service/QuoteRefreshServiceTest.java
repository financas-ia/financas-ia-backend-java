package com.example.financas.investment.service;

import com.example.financas.investment.client.MarketQuoteProvider;
import com.example.financas.investment.client.MarketQuoteProvider.Quote;
import com.example.financas.investment.client.MarketQuoteProvider.QuoteSourceBlockedException;
import com.example.financas.investment.domain.entity.AssetQuote;
import com.example.financas.investment.repository.AssetQuoteRepository;
import com.example.financas.investment.repository.InvestmentPositionRepository;
import com.example.financas.investment.repository.InvestmentPositionRepository.HeldAsset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class QuoteRefreshServiceTest {

    private static final Instant NOW = Instant.parse("2026-03-10T12:00:00Z");
    private static final Quote QUOTE = new Quote(new BigDecimal("10.50"), LocalDate.of(2026, 3, 9));

    private final MarketQuoteProvider provider = mock(MarketQuoteProvider.class);
    private final InvestmentPositionRepository assets = mock(InvestmentPositionRepository.class);
    private final AssetQuoteRepository quotes = mock(AssetQuoteRepository.class);
    private final List<Runnable> submitted = new ArrayList<>();
    private final QuoteRefreshService service = new QuoteRefreshService(provider, assets, quotes,
            mock(PlatformTransactionManager.class), Clock.fixed(NOW, ZoneOffset.UTC), 900, submitted::add);

    @BeforeEach
    void setUp() {
        when(provider.isEnabled()).thenReturn(true);
        when(provider.source()).thenReturn("brapi.dev");
        when(provider.quote(anyString())).thenReturn(QUOTE);
        List<HeldAsset> held = List.of(asset("STOCK", "CCCC3"), asset("STOCK", "AAAA3"), asset("ETF", "BBBB3"),
                asset("BDR", "AAAA3"), asset("CDB", "DDDD3"), asset("STOCK", "nao-e-codigo"));
        when(assets.findHeldAssets()).thenReturn(held);
        when(quotes.reserve(anyString(), anyString(), anyInt())).thenReturn(1);
    }

    private static HeldAsset asset(String subtype, String code) {
        HeldAsset asset = mock(HeldAsset.class);
        when(asset.getSubtype()).thenReturn(subtype);
        when(asset.getCode()).thenReturn(code);
        return asset;
    }

    @Test
    void refresh_savesPriceDateAndSource() {
        service.refresh();

        ArgumentCaptor<AssetQuote> saved = ArgumentCaptor.forClass(AssetQuote.class);
        verify(quotes, times(3)).save(saved.capture());
        assertThat(saved.getValue().getPrice()).isEqualTo("10.50");
        assertThat(saved.getValue().getQuotedAt()).isEqualTo(LocalDate.of(2026, 3, 9));
        assertThat(saved.getValue().getSource()).isEqualTo("brapi.dev");
        verify(quotes, times(3)).reserve("requests", "2026-03", 900);
    }

    @Test
    void refresh_alreadyFetchedToday_isSkipped() {
        when(quotes.findAll()).thenReturn(List.of(
                new AssetQuote("AAAA3", BigDecimal.ONE, LocalDate.of(2026, 3, 9), "x", NOW.minusSeconds(60)),
                new AssetQuote("BBBB3", BigDecimal.ONE, LocalDate.of(2026, 3, 8), "x", NOW.minusSeconds(90_000))));

        service.refresh();

        verify(provider, never()).quote("AAAA3");
        verify(provider).quote("BBBB3");
        verify(provider).quote("CCCC3");
    }

    @Test
    void refresh_oneAssetFails_theOthersAreUpdated() {
        when(provider.quote("BBBB3")).thenThrow(new IllegalStateException("x"));

        service.refresh();

        verify(quotes, times(2)).save(any());
    }

    @Test
    void refresh_sourceBlocked_stopsWithoutThrowing() {
        when(provider.quote("AAAA3")).thenThrow(new QuoteSourceBlockedException(429));

        assertThatCode(service::refresh).doesNotThrowAnyException();

        verify(provider, times(1)).quote(anyString());
        verify(quotes, never()).save(any());
    }

    @Test
    void refresh_monthlyLimitReached_makesNoRequest() {
        when(quotes.reserve(eq("requests"), anyString(), anyInt())).thenReturn(0);

        service.refresh();

        verify(provider, never()).quote(anyString());
    }

    @Test
    void refresh_whileAnotherIsRunning_doesNothing() {
        when(provider.quote("AAAA3")).thenAnswer(i -> {
            service.refresh();
            return QUOTE;
        });

        service.refresh();

        verify(provider, times(3)).quote(anyString());
    }

    @Test
    void requestRefresh_overTheDailyLimit_isIgnored() {
        when(quotes.reserve("on-demand", "2026-03-10", 5)).thenReturn(1, 0);

        service.requestRefresh();
        service.requestRefresh();

        assertThat(submitted).hasSize(1);
        verify(provider, never()).quote(anyString());
    }

    @Test
    void anyRefresh_withoutToken_doesNothing() {
        when(provider.isEnabled()).thenReturn(false);

        service.refresh();
        service.requestRefresh();

        verifyNoInteractions(quotes, assets);
        assertThat(submitted).isEmpty();
    }
}
