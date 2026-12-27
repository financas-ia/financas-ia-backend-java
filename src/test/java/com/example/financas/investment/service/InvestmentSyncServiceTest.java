package com.example.financas.investment.service;

import com.example.financas.investment.client.PluggyInvestment;
import com.example.financas.investment.client.PluggyInvestmentClient;
import com.example.financas.investment.domain.entity.InvestmentPosition;
import com.example.financas.investment.repository.InvestmentPositionRepository;
import com.example.financas.pluggy.domain.entity.Item;
import com.example.financas.pluggy.repository.ItemRepository;
import com.example.financas.shared.exception.ExternalServiceException;
import com.example.financas.user.domain.entity.User;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class InvestmentSyncServiceTest {

    private static final Instant NOW = Instant.parse("2026-03-10T12:00:00Z");
    private static final String ITEM = "pluggy-item";

    private final PluggyInvestmentClient client = mock(PluggyInvestmentClient.class);
    private final InvestmentPositionRepository positions = mock(InvestmentPositionRepository.class);
    private final ItemRepository items = mock(ItemRepository.class);
    private final SimpleMeterRegistry metrics = new SimpleMeterRegistry();
    private Item item;

    @BeforeEach
    void setUp() {
        User user = new User();
        user.setId(UUID.randomUUID());
        item = new Item();
        item.setId(UUID.randomUUID());
        item.setUser(user);
        when(items.findByPluggyItemId(ITEM)).thenReturn(Optional.of(item));
        when(client.isSandbox(ITEM)).thenReturn(true);
        when(positions.findByPluggyInvestmentIdIn(anyCollection())).thenReturn(List.of());
        when(positions.findByItemIdAndDeletedAtIsNull(item.getId())).thenReturn(List.of());
    }

    private InvestmentSyncService service(boolean sandboxOnly) {
        return new InvestmentSyncService(client, positions, items, mock(PlatformTransactionManager.class),
                Clock.fixed(NOW, ZoneOffset.UTC), metrics, sandboxOnly);
    }

    private static PluggyInvestment investment(String id) {
        PluggyInvestment i = new PluggyInvestment();
        i.setId(id);
        i.setType("FIXED_INCOME");
        i.setSubtype("CDB");
        i.setName("CDB Teste");
        i.setCurrencyCode("BRL");
        i.setBalance(new BigDecimal("1000.005"));
        i.setDueDate("2027-01-15T00:00:00.000Z");
        i.setStatus("ACTIVE");
        return i;
    }

    private static InvestmentPosition stored(String id) {
        InvestmentPosition p = new InvestmentPosition();
        p.setId(UUID.randomUUID());
        p.setPluggyInvestmentId(id);
        return p;
    }

    @SuppressWarnings("unchecked")
    private List<InvestmentPosition> saved() {
        ArgumentCaptor<Iterable<InvestmentPosition>> captor = ArgumentCaptor.forClass(Iterable.class);
        verify(positions).saveAll(captor.capture());
        return (List<InvestmentPosition>) captor.getValue();
    }

    private double outcome(String outcome) {
        var counter = metrics.find("investment.sync").tag("outcome", outcome).counter();
        return counter == null ? 0 : counter.count();
    }

    @Test
    void sync_newInvestment_savesScaledPositionOfItemOwner() {
        when(client.fetchAll(ITEM)).thenReturn(List.of(investment("i1")));

        service(true).sync(ITEM);

        assertThat(saved()).singleElement().satisfies(p -> {
            assertThat(p.getUserId()).isEqualTo(item.getUser().getId());
            assertThat(p.getItemId()).isEqualTo(item.getId());
            assertThat(p.getBalance()).isEqualTo(new BigDecimal("1000.01"));
            assertThat(p.getAmountProfit()).as("nao informado nao vira zero").isNull();
            assertThat(p.getDueDate()).isEqualTo(LocalDate.of(2027, 1, 15));
            assertThat(p.getSyncedAt()).isEqualTo(NOW);
        });
        assertThat(outcome("success")).isEqualTo(1);
    }

    @Test
    void sync_existingRemovedPosition_isUpdatedAndReactivated() {
        InvestmentPosition old = stored("i1");
        old.setDeletedAt(NOW.minusSeconds(60));
        when(positions.findByPluggyInvestmentIdIn(anyCollection())).thenReturn(List.of(old));
        when(client.fetchAll(ITEM)).thenReturn(List.of(investment("i1")));

        service(true).sync(ITEM);

        assertThat(saved()).containsExactly(old);
        assertThat(old.getDeletedAt()).isNull();
    }

    @Test
    void sync_missingOrWithdrawnPosition_isSoftDeleted() {
        InvestmentPosition missing = stored("sumiu");
        InvestmentPosition withdrawn = stored("resgatada");
        when(positions.findByItemIdAndDeletedAtIsNull(item.getId())).thenReturn(List.of(missing, withdrawn));
        PluggyInvestment redeemed = investment("resgatada");
        redeemed.setStatus("TOTAL_WITHDRAWAL");
        when(client.fetchAll(ITEM)).thenReturn(List.of(investment("i1"), redeemed));

        service(true).sync(ITEM);

        assertThat(saved()).hasSize(3);
        assertThat(missing.getDeletedAt()).isEqualTo(NOW);
        assertThat(withdrawn.getDeletedAt()).isEqualTo(NOW);
    }

    @Test
    void sync_emptyList_changesNothing() {
        when(client.fetchAll(ITEM)).thenReturn(List.of());

        service(true).sync(ITEM);

        verifyNoInteractions(positions);
    }

    @Test
    void sync_foreignCurrency_isIgnored() {
        PluggyInvestment usd = investment("usd");
        usd.setCurrencyCode("USD");
        when(client.fetchAll(ITEM)).thenReturn(List.of(usd, investment("i1")));

        service(true).sync(ITEM);

        assertThat(saved()).extracting(InvestmentPosition::getPluggyInvestmentId).containsExactly("i1");
    }

    @Test
    void sync_providerFails_doesNotThrowAndKeepsPortfolio() {
        when(client.fetchAll(ITEM)).thenThrow(new ExternalServiceException("fora"));

        assertThatCode(() -> service(true).sync(ITEM)).doesNotThrowAnyException();

        verifyNoInteractions(positions);
        assertThat(outcome("failure")).isEqualTo(1);
    }

    @Test
    void sync_realConnectorWithSandboxOnly_isSkipped() {
        when(client.isSandbox(ITEM)).thenReturn(false);

        service(true).sync(ITEM);

        verify(client, never()).fetchAll(any());
        assertThat(outcome("skipped")).isEqualTo(1);
    }

    @Test
    void sync_sandboxOnlyDisabled_doesNotCheckConnector() {
        when(client.fetchAll(ITEM)).thenReturn(List.of(investment("i1")));

        service(false).sync(ITEM);

        verify(client, never()).isSandbox(any());
        assertThat(saved()).hasSize(1);
    }
}
