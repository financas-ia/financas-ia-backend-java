package com.example.financas.pluggy.service;

import com.example.financas.pluggy.domain.entity.AccountEntity;
import com.example.financas.pluggy.domain.entity.CardMovement;
import com.example.financas.pluggy.domain.entity.Transactions;
import com.example.financas.pluggy.repository.TransactionsRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PluggyTransactionStoreTest {

    @Mock
    private TransactionsRepository repository;
    @InjectMocks
    private PluggyTransactionStoreImpl store;

    private static AccountEntity account() {
        AccountEntity a = new AccountEntity();
        a.setId(UUID.randomUUID());
        return a;
    }

    private static Transactions tx(AccountEntity account, String pluggyId, String amount, String category, UUID categoryId) {
        Transactions t = new Transactions();
        t.setAccount(account);
        t.setPluggyTransactionsId(pluggyId);
        t.setDescription("d-" + amount);
        t.setAmount(new BigDecimal(amount));
        t.setCategoryId(categoryId);
        return t;
    }

    @Test
    void upsert_novaEExistente_insereEAtualizaContando() {
        AccountEntity acc = account();
        Transactions existing = tx(acc, "p1", "-1.00", "Old", UUID.randomUUID());
        Transactions incomingUpdate = tx(acc, "p1", "-2.00", "New", UUID.randomUUID());
        Transactions incomingNew = tx(acc, "p2", "-3.00", "New", UUID.randomUUID());
        when(repository.findByAccountInAndPluggyTransactionsIdIn(any(), any())).thenReturn(List.of(existing));

        PluggyTransactionStore.UpsertResult result = store.upsert(List.of(incomingUpdate, incomingNew));

        assertThat(result.inserted()).isEqualTo(1);
        assertThat(result.updated()).isEqualTo(1);
        assertThat(existing.getAmount()).isEqualByComparingTo("-2.00");
        assertThat(existing.getCategoryId()).isEqualTo(incomingUpdate.getCategoryId());
        ArgumentCaptor<List<Transactions>> saved = ArgumentCaptor.forClass(List.class);
        verify(repository).saveAll(saved.capture());
        assertThat(saved.getValue()).containsExactlyInAnyOrder(existing, incomingNew);
    }

    @Test
    void upsert_categoriaTrocadaPeloUsuario_naoSobrescreveCategoriaMasAtualizaValor() {
        AccountEntity acc = account();
        UUID chosen = UUID.randomUUID();
        Transactions existing = tx(acc, "p1", "-1.00", "Old", chosen);
        existing.setCategoryOverridden(true);
        Transactions incoming = tx(acc, "p1", "-9.00", "New", UUID.randomUUID());
        when(repository.findByAccountInAndPluggyTransactionsIdIn(any(), any())).thenReturn(List.of(existing));

        store.upsert(List.of(incoming));

        assertThat(existing.getAmount()).isEqualByComparingTo("-9.00");
        assertThat(existing.getCategoryId()).isEqualTo(chosen);
    }

    @Test
    void upsert_loteComRepetidoNaMesmaChave_mantemOUltimoESalvaUmaVez() {
        AccountEntity acc = account();
        Transactions first = tx(acc, "p1", "-1.00", "A", UUID.randomUUID());
        Transactions last = tx(acc, "p1", "-7.00", "B", UUID.randomUUID());
        when(repository.findByAccountInAndPluggyTransactionsIdIn(any(), any())).thenReturn(List.of());

        PluggyTransactionStore.UpsertResult result = store.upsert(List.of(first, last));

        assertThat(result.inserted()).isEqualTo(1);
        assertThat(result.updated()).isZero();
        ArgumentCaptor<List<Transactions>> saved = ArgumentCaptor.forClass(List.class);
        verify(repository).saveAll(saved.capture());
        assertThat(saved.getValue()).containsExactly(last);
    }

    @Test
    void upsert_existente_atualizaClassificacaoDoPayload() {
        AccountEntity acc = account();
        Transactions classified = tx(acc, "p1", "-1.00", "A", UUID.randomUUID());
        Transactions unclassified = tx(acc, "p2", "5.00", "A", UUID.randomUUID());
        unclassified.setCardMovement(CardMovement.REFUND);
        unclassified.setOwnTransfer(true);
        Transactions incomingClassified = tx(acc, "p1", "-1.00", "A", UUID.randomUUID());
        incomingClassified.setCardMovement(CardMovement.BILL_PAYMENT);
        incomingClassified.setOwnTransfer(true);
        Transactions incomingPlain = tx(acc, "p2", "5.00", "A", UUID.randomUUID());
        when(repository.findByAccountInAndPluggyTransactionsIdIn(any(), any()))
                .thenReturn(List.of(classified, unclassified));

        store.upsert(List.of(incomingClassified, incomingPlain));

        assertThat(classified.getCardMovement()).isEqualTo(CardMovement.BILL_PAYMENT);
        assertThat(unclassified.getCardMovement()).isNull();
        assertThat(classified.isOwnTransfer()).isTrue();
        assertThat(unclassified.isOwnTransfer()).isFalse();
    }

    @Test
    void upsert_removidoQueVoltaAserEnviado_limpaAMarca() {
        AccountEntity acc = account();
        Transactions existing = tx(acc, "p1", "-1.00", "A", UUID.randomUUID());
        existing.setRemovedAt(java.time.Instant.parse("2026-03-10T00:00:00Z"));
        when(repository.findByAccountInAndPluggyTransactionsIdIn(any(), any())).thenReturn(List.of(existing));

        PluggyTransactionStore.UpsertResult result =
                store.upsert(List.of(tx(acc, "p1", "-1.00", "A", UUID.randomUUID())));

        assertThat(existing.getRemovedAt()).isNull();
        assertThat(result.inserted()).isZero();
        assertThat(result.updated()).isEqualTo(1);
    }

    @Test
    void upsert_listaVazia_naoAcessaORepositorio() {
        assertThat(store.upsert(List.of()).inserted()).isZero();
        verify(repository, never()).saveAll(any());
    }

    @Test
    void findKnownPluggyIds_semContas_devolveVazio() {
        assertThat(store.findKnownPluggyIds(List.of())).isEmpty();
        AccountEntity acc = account();
        when(repository.findByAccount(List.of(acc))).thenReturn(Set.of("p1"));
        assertThat(store.findKnownPluggyIds(List.of(acc))).containsExactly("p1");
    }
}
