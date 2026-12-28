package com.example.financas.investment.service;

import com.example.financas.investment.repository.AssetQuoteRepository;
import com.example.financas.investment.service.MarketDataQuota.Limit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MarketDataQuotaTest {

    private final AssetQuoteRepository usage = mock(AssetQuoteRepository.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private final SimpleTransactionStatus status = new SimpleTransactionStatus();
    // 01:00 UTC do dia 1 ainda e o ultimo dia do mes anterior em Sao Paulo.
    private final MarketDataQuota quota = new MarketDataQuota(usage, transactions,
            Clock.fixed(Instant.parse("2026-12-01T01:00:00Z"), ZoneOffset.UTC), 900);

    @BeforeEach
    void setUp() {
        when(transactions.getTransaction(any())).thenReturn(status);
        when(usage.reserve(anyString(), anyString(), anyInt())).thenReturn(1);
    }

    @Test
    void reserveRequest_withRoom_countsEveryLimitInItsPeriod() {
        assertThat(quota.reserveRequest(Limit.daily("history", 40), Limit.monthly("history", 500))).isTrue();

        verify(usage).reserve("history", "2026-11-30", 40);
        verify(usage).reserve("history", "2026-11", 500);
        verify(usage).reserve("requests", "2026-11", 900);
        assertThat(status.isRollbackOnly()).isFalse();
    }

    @Test
    void reserveRequest_generalLimitReached_undoesTheOthers() {
        when(usage.reserve(eq("requests"), anyString(), anyInt())).thenReturn(0);

        assertThat(quota.reserveRequest(Limit.daily("history", 40))).isFalse();

        assertThat(status.isRollbackOnly()).isTrue();
    }

    @Test
    void reserveRequest_ownLimitReached_doesNotTouchTheGeneralOne() {
        when(usage.reserve(eq("history"), anyString(), anyInt())).thenReturn(0);

        assertThat(quota.reserveRequest(Limit.daily("history", 40))).isFalse();

        assertThat(status.isRollbackOnly()).isTrue();
        verify(usage, never()).reserve(eq("requests"), anyString(), anyInt());
    }
}
