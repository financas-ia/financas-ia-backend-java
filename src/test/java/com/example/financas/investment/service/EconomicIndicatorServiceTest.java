package com.example.financas.investment.service;

import com.example.financas.investment.client.EconomicIndicatorProvider;
import com.example.financas.investment.client.EconomicIndicatorProvider.Observation;
import com.example.financas.investment.domain.entity.MarketIndicator;
import com.example.financas.investment.domain.enums.IndicatorCode;
import com.example.financas.investment.repository.MarketIndicatorRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class EconomicIndicatorServiceTest {

    private static final Instant NOW = Instant.parse("2026-03-10T12:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 3, 10);

    private final EconomicIndicatorProvider provider = mock(EconomicIndicatorProvider.class);
    private final MarketIndicatorRepository repository = mock(MarketIndicatorRepository.class);
    private final List<MarketIndicator> stored = new ArrayList<>();
    private final EconomicIndicatorService service = new EconomicIndicatorService(provider, repository,
            mock(PlatformTransactionManager.class), Clock.fixed(NOW, ZoneOffset.UTC));

    @BeforeEach
    void setUp() {
        when(repository.findAll()).thenAnswer(i -> List.copyOf(stored));
        when(repository.saveAll(anyIterable())).thenAnswer(i -> {
            Iterable<MarketIndicator> saved = i.getArgument(0);
            saved.forEach(s -> {
                stored.removeIf(old -> old.getCode() == s.getCode());
                stored.add(s);
            });
            return List.of();
        });
    }

    private static MarketIndicator indicator(IndicatorCode code, Instant fetchedAt) {
        return new MarketIndicator(code, code.series(), new BigDecimal("14.25"), LocalDate.of(2026, 3, 1), fetchedAt);
    }

    @Test
    void stored_neverAsksTheSource() {
        stored.add(indicator(IndicatorCode.SELIC_TARGET, NOW.minusSeconds(200_000)));

        assertThat(service.stored()).extracting(MarketIndicator::getCode).containsExactly(IndicatorCode.SELIC_TARGET);

        verifyNoInteractions(provider);
    }

    @Test
    void current_futureSeriesDate_isLimitedToTheQueryDate() {
        when(provider.latest(any())).thenReturn(new Observation(new BigDecimal("15.00"), TODAY.plusDays(30)));

        assertThat(service.current()).hasSize(3).allSatisfy(i -> assertThat(i.getReferenceDate()).isEqualTo(TODAY));
    }

    @Test
    void current_sourceDown_keepsLastValueWithOriginalDate() {
        stored.add(indicator(IndicatorCode.SELIC_TARGET, NOW.minusSeconds(200_000)));
        when(provider.latest(any())).thenThrow(new IllegalStateException("fora"));

        assertThat(service.current()).singleElement()
                .satisfies(i -> assertThat(i.getReferenceDate()).isEqualTo(LocalDate.of(2026, 3, 1)));
    }

    @Test
    void current_afterFailure_waitsBeforeAskingAgain() {
        when(provider.latest(any())).thenThrow(new IllegalStateException("fora"));

        service.current();
        service.current();

        verify(provider, org.mockito.Mockito.times(3)).latest(any());
    }

    @Test
    void refresh_fetchedToday_isNotRequestedAgain() {
        for (IndicatorCode code : IndicatorCode.values()) {
            stored.add(indicator(code, NOW.minusSeconds(60)));
        }

        service.refresh();

        verify(provider, never()).latest(any());
    }
}
