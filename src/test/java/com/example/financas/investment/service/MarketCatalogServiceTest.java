package com.example.financas.investment.service;

import com.example.financas.investment.client.MarketCatalogProvider;
import com.example.financas.investment.client.MarketCatalogProvider.CatalogPage;
import com.example.financas.investment.client.MarketCatalogProvider.Listing;
import com.example.financas.investment.client.MarketQuoteProvider.QuoteSourceBlockedException;
import com.example.financas.investment.repository.MarketAssetRepository;
import com.example.financas.investment.repository.MarketDataStore;
import com.example.financas.investment.service.MarketDataQuota.Limit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.client.ResourceAccessException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class MarketCatalogServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-28T22:30:05Z");
    private static final Instant STALE = NOW.minus(Duration.ofHours(24)).minusSeconds(1);
    private static final Limit PER_DAY = Limit.daily("catalog", 3);

    private final MarketCatalogProvider provider = mock(MarketCatalogProvider.class);
    private final MarketAssetRepository assets = mock(MarketAssetRepository.class);
    private final MarketDataStore store = mock(MarketDataStore.class);
    private final MarketDataQuota quota = mock(MarketDataQuota.class);
    private final List<Runnable> submitted = new ArrayList<>();
    private final Clock clock = mock(Clock.class);
    private final MarketCatalogService service = new MarketCatalogService(provider, assets, store, quota,
            mock(PlatformTransactionManager.class), clock, 3, submitted::add);

    @BeforeEach
    void setUp() {
        at(Duration.ZERO);
        when(provider.isEnabled()).thenReturn(true);
        when(quota.reserveRequest(PER_DAY)).thenReturn(true);
        when(quota.reserveRequest()).thenReturn(true);
        when(provider.page(1)).thenReturn(page(600, true));
        when(provider.page(2)).thenReturn(page(400, false));
    }

    private void at(Duration elapsed) {
        when(clock.instant()).thenReturn(NOW.plus(elapsed));
    }

    private static CatalogPage page(int size, boolean hasNext) {
        return new CatalogPage(Collections.nCopies(size, new Listing("PETR4", "Petrobras", "stock", null, null, null)), hasNext);
    }

    @Test
    void refresh_allPages_storesOneAtATimeThenPublishesAndHidesTheMissing() {
        service.refresh();

        verify(store).upsert(argThat(list -> list.size() == 600));
        verify(store).upsert(argThat(list -> list.size() == 400));
        verify(store).publish(NOW);
        verify(store).deactivateMissing(NOW);
        verify(quota).reserveRequest(PER_DAY);
        verify(quota).reserveRequest();
    }

    @Test
    void refresh_secondPageFails_keepsTheFirstAndDeactivatesNothing() {
        for (RuntimeException failure : List.of(new IllegalStateException("x"), new QuoteSourceBlockedException(429),
                new ResourceAccessException("x"))) {
            doThrow(failure).when(provider).page(2);

            assertThatCode(service::refresh).doesNotThrowAnyException();
        }

        verify(store, times(3)).upsert(any());
        verify(store, never()).publish(any());
        verify(store, never()).deactivateMissing(any());
    }

    @Test
    void refresh_quotaEndsBetweenPages_doesNotCallTheSource() {
        when(quota.reserveRequest()).thenReturn(false);

        service.refresh();

        verify(provider, never()).page(2);
        verify(store, never()).publish(any());
    }

    @Test
    void refresh_dailyLimitReached_makesNoRequest() {
        when(quota.reserveRequest(PER_DAY)).thenReturn(false);

        service.refresh();

        verify(provider, never()).page(anyInt());
    }

    @Test
    void refresh_fewerThanTheMinimum_deactivatesNothing() {
        when(provider.page(2)).thenReturn(page(399, false));

        service.refresh();

        verify(store).publish(NOW);
        verify(store, never()).deactivateMissing(any());
    }

    @Test
    void refresh_sourceNeverEnds_stopsAtTheMaximum() {
        when(provider.page(anyInt())).thenReturn(page(1, true));

        service.refresh();

        verify(provider, times(MarketCatalogService.MAX_PAGES)).page(anyInt());
        verify(store, never()).publish(any());
    }

    @Test
    void refreshIfStale_twoRequestsAtTheSameTime_startOneLoad() {
        when(assets.findLastCompleteSync()).thenReturn(STALE);

        service.refreshIfStale(STALE);
        service.refreshIfStale(null);
        assertThat(submitted).hasSize(1);
        verify(provider, never()).page(anyInt());

        submitted.getFirst().run();
        verify(provider).page(1);
    }

    @Test
    void refreshIfStale_beforeTheRetryInterval_doesNotSubmitAgain() {
        service.refreshIfStale(STALE);
        submitted.getFirst().run();

        at(MarketCatalogService.RETRY_INTERVAL.minusSeconds(1));
        service.refreshIfStale(STALE);
        assertThat(submitted).hasSize(1);

        at(MarketCatalogService.RETRY_INTERVAL);
        service.refreshIfStale(STALE);
        assertThat(submitted).hasSize(2);
    }

    @Test
    void refresh_job_ignoresTheRetryInterval() {
        service.refreshIfStale(STALE);
        submitted.getFirst().run();

        service.refresh();

        verify(provider, times(2)).page(1);
    }

    @Test
    void refresh_databaseFails_isThrownToTheJobAndReleases() {
        doThrow(new DataAccessResourceFailureException("x")).when(store).upsert(any());

        assertThatThrownBy(service::refresh).isInstanceOf(DataAccessResourceFailureException.class);
        assertThatThrownBy(service::refresh).as("liberado").isInstanceOf(DataAccessResourceFailureException.class);

        verify(provider, times(2)).page(1);
    }

    @Test
    void refreshIfStale_databaseFails_throwsNothingAndReleases() {
        doThrow(new DataAccessResourceFailureException("x")).when(store).upsert(any());

        service.refreshIfStale(STALE);
        assertThatCode(submitted.getFirst()::run).doesNotThrowAnyException();

        at(MarketCatalogService.RETRY_INTERVAL);
        service.refreshIfStale(STALE);
        assertThat(submitted).hasSize(2);
    }

    @Test
    void refreshIfStale_anotherLoadJustFinished_makesNoRequest() {
        when(assets.findLastCompleteSync()).thenReturn(NOW);

        service.refreshIfStale(STALE);
        submitted.getFirst().run();

        verify(provider, never()).page(anyInt());
    }

    @Test
    void refreshIfStale_recentCatalogOrNoToken_doesNothing() {
        service.refreshIfStale(NOW.minus(Duration.ofHours(23)));
        when(provider.isEnabled()).thenReturn(false);
        service.refreshIfStale(null);
        service.refresh();

        assertThat(submitted).isEmpty();
        verifyNoInteractions(store, quota);
    }
}
