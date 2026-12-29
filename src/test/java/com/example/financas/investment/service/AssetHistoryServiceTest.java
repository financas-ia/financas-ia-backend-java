package com.example.financas.investment.service;

import com.example.financas.investment.client.MarketCatalogProvider;
import com.example.financas.investment.client.MarketCatalogProvider.PricePoint;
import com.example.financas.investment.client.MarketQuoteProvider.QuoteSourceBlockedException;
import com.example.financas.investment.domain.dto.AssetHistoryDTO;
import com.example.financas.investment.domain.dto.AssetHistoryDTO.Status;
import com.example.financas.investment.domain.entity.AssetPriceHistory;
import com.example.financas.investment.domain.entity.MarketAsset;
import com.example.financas.investment.domain.enums.MarketAssetType;
import com.example.financas.investment.repository.AssetPriceHistoryRepository;
import com.example.financas.investment.repository.MarketAssetRepository;
import com.example.financas.investment.repository.MarketDataStore;
import com.example.financas.investment.service.MarketDataQuota.Limit;
import com.example.financas.shared.exception.NotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AssetHistoryServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-28T14:40:00Z");
    private static final LocalDate DAY = LocalDate.of(2026, 9, 28);
    private static final Limit[] LIMITS = {Limit.daily("history:MXRF11", 2), Limit.daily("history", 40), Limit.monthly("history", 500)};

    private final MarketCatalogProvider provider = mock(MarketCatalogProvider.class);
    private final MarketAssetRepository assets = mock(MarketAssetRepository.class);
    private final AssetPriceHistoryRepository histories = mock(AssetPriceHistoryRepository.class);
    private final MarketDataStore store = mock(MarketDataStore.class);
    private final MarketDataQuota quota = mock(MarketDataQuota.class);
    private final List<Runnable> submitted = new ArrayList<>();
    private final AssetHistoryService service = new AssetHistoryService(provider, assets, histories, store, quota,
            mock(PlatformTransactionManager.class), Clock.fixed(NOW, ZoneOffset.UTC), 40, 500, submitted::add);

    @BeforeEach
    void setUp() {
        when(provider.isEnabled()).thenReturn(true);
        when(provider.source()).thenReturn("brapi.dev");
        when(quota.reserveRequest(LIMITS)).thenReturn(true);
        stored(null);
    }

    private void stored(Instant fetchedAt, AssetPriceHistory... points) {
        when(assets.findByCodeAndActiveTrue("MXRF11")).thenReturn(Optional.of(asset(fetchedAt)));
        when(histories.findByAssetCodeOrderByTradeDate("MXRF11")).thenReturn(List.of(points));
    }

    private static MarketAsset asset(Instant fetchedAt) {
        return new MarketAsset("MXRF11", "Maxi", "MXRF11 MAXI", MarketAssetType.REAL_ESTATE_FUND, null, null, null, true, NOW,
                fetchedAt);
    }

    private static AssetPriceHistory point() {
        return new AssetPriceHistory("MXRF11", DAY, new BigDecimal("9.01"));
    }

    @Test
    void history_neverFetched_isPendingAndSavesInBackground() {
        when(provider.history("MXRF11")).thenReturn(List.of(new PricePoint(DAY, new BigDecimal("9.01"))));

        assertThat(service.history(" mxrf11 ").status()).isEqualTo(Status.PENDING);
        assertThat(service.history("MXRF11").status()).as("busca em andamento").isEqualTo(Status.PENDING);
        assertThat(submitted).hasSize(1);
        verify(provider, never()).history(anyString());

        submitted.getFirst().run();
        verify(store).replaceHistory("MXRF11", List.of(new PricePoint(DAY, new BigDecimal("9.010000"))), NOW);
    }

    @Test
    void history_recentPoints_areReturnedWithoutFetching() {
        stored(NOW.minus(Duration.ofHours(24)), point());

        AssetHistoryDTO result = service.history("MXRF11");

        assertThat(result.status()).isEqualTo(Status.READY);
        assertThat(result.points()).containsExactly(new AssetHistoryDTO.Point(DAY, new BigDecimal("9.01")));
        assertThat(result.source()).isEqualTo("brapi.dev");
        assertThat(submitted).isEmpty();
        verifyNoInteractions(quota);
    }

    @Test
    void history_oldPoints_areReadyAndRefreshedInBackground() {
        stored(NOW.minus(Duration.ofHours(25)), point());

        assertThat(service.history("MXRF11").status()).isEqualTo(Status.READY);

        assertThat(submitted).hasSize(1);
    }

    @Test
    void history_quotaReached_isUnavailableWithoutCallingTheSource() {
        when(quota.reserveRequest(LIMITS)).thenReturn(false);

        assertThat(service.history("MXRF11").status()).isEqualTo(Status.UNAVAILABLE);

        assertThat(submitted).isEmpty();
        verify(provider, never()).history(anyString());
    }

    @Test
    void history_withoutToken_showsWhatIsStored() {
        when(provider.isEnabled()).thenReturn(false);
        assertThat(service.history("MXRF11").status()).isEqualTo(Status.UNAVAILABLE);

        stored(NOW.minus(Duration.ofDays(30)), point());
        assertThat(service.history("MXRF11").status()).isEqualTo(Status.READY);

        verifyNoInteractions(quota);
    }

    @Test
    void history_fetchFailsOrComesEmpty_keepsStoredDataAndAllowsAnotherAttempt() {
        doThrow(new IllegalStateException("x")).when(provider).history("MXRF11");
        service.history("MXRF11");
        assertThatCode(submitted.get(0)::run).doesNotThrowAnyException();

        doThrow(new QuoteSourceBlockedException(429)).when(provider).history("MXRF11");
        service.history("MXRF11");
        assertThatCode(submitted.get(1)::run).doesNotThrowAnyException();

        doReturn(List.of()).when(provider).history("MXRF11");
        service.history("MXRF11");
        submitted.get(2).run();

        verify(store, never()).replaceHistory(any(), any(), any());
    }

    @Test
    void history_storedByAnotherFetchAfterTheRead_isReadyWithoutReserving() {
        MarketAsset before = asset(null);
        MarketAsset after = asset(NOW);
        when(assets.findByCodeAndActiveTrue("MXRF11")).thenReturn(Optional.of(before), Optional.of(after));
        when(histories.findByAssetCodeOrderByTradeDate("MXRF11")).thenReturn(List.of(), List.of(point()));

        AssetHistoryDTO result = service.history("MXRF11");

        assertThat(result.status()).isEqualTo(Status.READY);
        assertThat(result.points()).containsExactly(new AssetHistoryDTO.Point(DAY, new BigDecimal("9.01")));
        assertThat(result.fetchedAt()).isEqualTo(NOW);
        assertThat(submitted).isEmpty();
        verifyNoInteractions(quota);
    }

    @Test
    void history_unknownOrInactiveAsset_isNotFound() {
        assertThatThrownBy(() -> service.history("XXXX3")).isInstanceOf(NotFoundException.class);

        assertThat(submitted).isEmpty();
        verifyNoInteractions(quota);
    }
}
