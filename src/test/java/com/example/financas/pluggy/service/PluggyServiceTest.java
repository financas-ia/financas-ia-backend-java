package com.example.financas.pluggy.service;

import ai.pluggy.client.response.Account;
import ai.pluggy.client.response.ItemResponse;
import ai.pluggy.client.response.Transaction;
import com.example.financas.shared.exception.ExternalServiceException;
import com.example.financas.shared.exception.ForbiddenException;
import org.mockito.InOrder;
import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.pluggy.domain.dto.SaveItemDTO;
import com.example.financas.pluggy.domain.entity.AccountEntity;
import com.example.financas.pluggy.domain.entity.Item;
import com.example.financas.pluggy.domain.entity.ItemStatus;
import com.example.financas.pluggy.domain.entity.PluggyWebhookEvent;
import com.example.financas.pluggy.repository.AccountRepository;
import com.example.financas.pluggy.repository.ItemRepository;
import com.example.financas.user.domain.entity.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import com.example.financas.config.db.DbContext;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PluggyServiceTest {

    @Mock
    private ItemRepository itemRepository;

    @Mock
    private AccountRepository accountRepository;

    @Mock
    private com.example.financas.pluggy.repository.TransactionsRepository transactionsRepository;

    @Mock
    private WebhookService webhookService;

    @Mock
    private com.example.financas.investment.service.InvestmentSyncService investmentSyncService;

    @Mock
    private PlatformTransactionManager transactionManager;

    @Mock
    private java.time.Clock clock;

    @InjectMocks
    private PluggyService pluggyService;

    private static Item itemOf(UUID ownerId) {
        User owner = new User();
        owner.setId(ownerId);
        Item item = new Item();
        item.setPluggyItemId("item-123");
        item.setUser(owner);
        return item;
    }

    private static Account account(String id) {
        Account acc = mock(Account.class);
        when(acc.getId()).thenReturn(id);
        return acc;
    }

    @Test
    @DisplayName("update - Deve buscar o item em contexto de sistema e persistir como o dono")
    void update_ItemUpdated_LooksUpAsSystemAndProcessesAsOwner() {
        UUID ownerId = UUID.randomUUID();
        Item item = itemOf(ownerId);
        List<DbContext.Resolved> seen = new java.util.ArrayList<>();
        when(itemRepository.findByPluggyItemId("item-123")).thenAnswer(inv -> {
            seen.add(DbContext.resolve().orElse(null));
            return Optional.of(item);
        });
        Account acc = account("acc-1");
        when(webhookService.fetchAccounts("item-123")).thenReturn(List.of(acc));
        when(webhookService.saveAccounts(anyList(), eq(item))).thenAnswer(inv -> {
            seen.add(DbContext.resolve().orElse(null));
            return List.of();
        });

        pluggyService.process(PluggyWebhookEvent.ITEM_UPDATED, "item-123");

        assertEquals(4, seen.size());
        assertTrue(seen.get(0).system());
        assertEquals("pluggy:webhook-lookup", seen.get(0).reason());
        for (int i = 1; i < 4; i++) {
            assertFalse(seen.get(i).system());
            assertEquals(ownerId, seen.get(i).userId());
        }
    }

    @Test
    @DisplayName("update - Item desconectado nao e sincronizado")
    void update_itemDesconectado_naoSincroniza() {
        Item item = itemOf(UUID.randomUUID());
        item.setDisconnectedAt(java.time.Instant.now());
        when(itemRepository.findByPluggyItemId("item-123")).thenReturn(Optional.of(item));

        pluggyService.process(PluggyWebhookEvent.ITEM_UPDATED, "item-123");

        verifyNoInteractions(webhookService);
    }

    @Test
    @DisplayName("update - ITEM_UPDATED busca na Pluggy antes de abrir a transacao e persiste depois")
    void update_ItemUpdated_httpBeforeTransaction() {
        Item item = itemOf(UUID.randomUUID());
        when(itemRepository.findByPluggyItemId("item-123")).thenReturn(Optional.of(item));
        Account acc = account("acc-1");
        when(webhookService.fetchAccounts("item-123")).thenReturn(List.of(acc));

        pluggyService.process(PluggyWebhookEvent.ITEM_UPDATED, "item-123");

        InOrder order = inOrder(webhookService, transactionManager);
        order.verify(webhookService).fetchAccounts("item-123");
        order.verify(webhookService).fetchTransactions(List.of("acc-1"), null);
        order.verify(transactionManager).getTransaction(any());
        order.verify(webhookService).saveAccounts(anyList(), eq(item));
        order.verify(webhookService).saveTransactions(any(), anyList());
        order.verify(transactionManager).commit(any());
    }

    @Test
    @DisplayName("syncItem - Carga completa pendente ignora a ultima sincronizacao; a seguinte volta a ser incremental")
    void syncItem_fullSyncRequired_fetchesAllOnceThenIncremental() {
        Item item = itemOf(UUID.randomUUID());
        item.setLastSyncedAt(java.time.Instant.now());
        item.setFullSyncRequired(true);
        when(itemRepository.findByPluggyItemId("item-123")).thenReturn(Optional.of(item));
        Account acc = account("acc-1");
        when(webhookService.fetchAccounts("item-123")).thenReturn(List.of(acc));
        when(clock.instant()).thenReturn(java.time.Instant.parse("2026-12-20T12:00:00Z"));

        pluggyService.syncItem("item-123");

        verify(webhookService).fetchTransactions(List.of("acc-1"), null);
        assertFalse(item.isFullSyncRequired());

        pluggyService.syncItem("item-123");

        verify(webhookService).fetchTransactions(List.of("acc-1"), java.time.LocalDate.of(2026, 11, 20));
    }

    @Test
    @DisplayName("syncItem - Falha ou lista de contas vazia mantem a carga completa pendente")
    void syncItem_failureOrNoAccounts_keepsFullSyncPending() {
        Item item = itemOf(UUID.randomUUID());
        item.setLastSyncedAt(java.time.Instant.now());
        item.setFullSyncRequired(true);
        when(itemRepository.findByPluggyItemId("item-123")).thenReturn(Optional.of(item));
        when(webhookService.fetchAccounts("item-123"))
                .thenThrow(new ExternalServiceException("fora")).thenReturn(List.of());

        assertThrows(ExternalServiceException.class, () -> pluggyService.syncItem("item-123"));
        assertTrue(item.isFullSyncRequired());

        pluggyService.syncItem("item-123");
        assertTrue(item.isFullSyncRequired());
    }

    @Test
    @DisplayName("update - Falha da Pluggy na busca nao abre transacao nem grava nada")
    void update_pluggyFails_noTransactionAndNothingSaved() {
        Item item = itemOf(UUID.randomUUID());
        when(itemRepository.findByPluggyItemId("item-123")).thenReturn(Optional.of(item));
        when(webhookService.fetchAccounts("item-123")).thenThrow(new ExternalServiceException("fora"));

        assertThrows(ExternalServiceException.class, () -> pluggyService.process(PluggyWebhookEvent.ITEM_UPDATED, "item-123"));

        verify(transactionManager, never()).getTransaction(any());
        verify(webhookService, never()).saveAccounts(any(), any());
        verify(itemRepository, never()).save(any());
    }

    @Test
    @DisplayName("update - Falha na persistencia faz rollback e nao marca o item como UPDATED")
    void update_persistFails_rollsBack() {
        Item item = itemOf(UUID.randomUUID());
        item.setStatus(ItemStatus.OUTDATED);
        when(itemRepository.findByPluggyItemId("item-123")).thenReturn(Optional.of(item));
        when(webhookService.fetchAccounts("item-123")).thenReturn(List.of());
        doThrow(new IllegalStateException("db")).when(webhookService).saveTransactions(any(), anyList());

        assertThrows(IllegalStateException.class, () -> pluggyService.process(PluggyWebhookEvent.ITEM_UPDATED, "item-123"));

        verify(transactionManager).rollback(any());
        verify(itemRepository, never()).save(any());
        assertEquals(ItemStatus.OUTDATED, item.getStatus());
    }

    @Test
    @DisplayName("update - Item inexistente no passo 1 lanca NotFoundException sem chamar o WebhookService")
    void update_ItemMissingInLookup_ThrowsNotFoundAndNeverCallsWebhookService() {
        when(itemRepository.findByPluggyItemId("item-x")).thenReturn(Optional.empty());

        assertThrows(NotFoundException.class, () -> pluggyService.process(PluggyWebhookEvent.ITEM_UPDATED, "item-x"));

        verifyNoInteractions(webhookService);
        verify(itemRepository, never()).save(any());
    }

    @Test
    @DisplayName("update - ITEM_ERROR grava status ERROR como o dono do item")
    void update_ItemError_SavesErrorStatusAsOwner() {
        UUID ownerId = UUID.randomUUID();
        Item item = itemOf(ownerId);
        when(itemRepository.findByPluggyItemId("item-123")).thenReturn(Optional.of(item));
        AtomicReference<DbContext.Resolved> seen = new AtomicReference<>();
        when(itemRepository.save(item)).thenAnswer(inv -> {
            seen.set(DbContext.resolve().orElse(null));
            return item;
        });

        pluggyService.process(PluggyWebhookEvent.ITEM_ERROR, "item-123");

        assertEquals(ItemStatus.ERROR, item.getStatus());
        assertEquals(ownerId, seen.get().userId());
        assertFalse(seen.get().system());
        verifyNoInteractions(webhookService);
    }

    @Test
    @DisplayName("startAccount - Busca tudo na Pluggy e so entao abre a transacao para persistir")
    void startAccount_Success_httpBeforeTransaction() {
        SaveItemDTO dto = new SaveItemDTO("item-123");
        User user = new User();
        ItemResponse itemResponse = mock(ItemResponse.class);
        Account acc = account("acc-1");
        Item mockItem = new Item();
        List<AccountEntity> saved = List.of(new AccountEntity());
        Map<String, List<Transaction>> txs = Map.of("acc-1", List.of());
        when(webhookService.fetchItem(dto, user)).thenReturn(itemResponse);
        when(webhookService.fetchAccounts("item-123")).thenReturn(List.of(acc));
        when(webhookService.fetchTransactions(List.of("acc-1"), null)).thenReturn(txs);
        when(webhookService.saveItem(itemResponse, user)).thenReturn(mockItem);
        when(webhookService.saveAccounts(List.of(acc), mockItem)).thenReturn(saved);

        pluggyService.startAccount(dto, user);

        InOrder order = inOrder(webhookService, transactionManager);
        order.verify(webhookService).fetchItem(dto, user);
        order.verify(webhookService).fetchAccounts("item-123");
        order.verify(webhookService).fetchTransactions(List.of("acc-1"), null);
        order.verify(transactionManager).getTransaction(any());
        order.verify(webhookService).saveItem(itemResponse, user);
        order.verify(webhookService).saveAccounts(List.of(acc), mockItem);
        order.verify(webhookService).saveTransactions(txs, saved);
        order.verify(transactionManager).commit(any());
    }

    @Test
    @DisplayName("startAccount - Falha da Pluggy no meio nao abre transacao nem salva nada")
    void startAccount_pluggyFailsMidway_savesNothing() {
        SaveItemDTO dto = new SaveItemDTO("item-123");
        User user = new User();
        ItemResponse itemResponse = mock(ItemResponse.class);
        when(webhookService.fetchItem(dto, user)).thenReturn(itemResponse);
        Account acc = account("acc-1");
        when(webhookService.fetchAccounts("item-123")).thenReturn(List.of(acc));
        when(webhookService.fetchTransactions(anyList(), any())).thenThrow(new ExternalServiceException("fora"));

        assertThrows(ExternalServiceException.class, () -> pluggyService.startAccount(dto, user));

        verify(transactionManager, never()).getTransaction(any());
        verify(webhookService, never()).saveItem(any(), any());
    }

    private static org.springframework.dao.DataIntegrityViolationException itemUniqueViolation() {
        return new org.springframework.dao.DataIntegrityViolationException("could not execute statement",
                new java.sql.SQLException("duplicate key value violates unique constraint \"uk_tb_items_pluggy_item_id\""));
    }

    @Test
    @DisplayName("startAccount - Outra violacao de constraint e relancada, sem virar 409 de item")
    void startAccount_otherConstraintViolation_rethrowsOriginal() {
        SaveItemDTO dto = new SaveItemDTO("item-123");
        User user = new User();
        ItemResponse itemResponse = mock(ItemResponse.class);
        when(webhookService.fetchItem(dto, user)).thenReturn(itemResponse);
        when(webhookService.fetchAccounts("item-123")).thenReturn(List.of());
        var original = new org.springframework.dao.DataIntegrityViolationException("x",
                new java.sql.SQLException("null value in column \"name\" violates not-null constraint"));
        when(webhookService.saveItem(itemResponse, user)).thenThrow(original);

        var thrown = assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> pluggyService.startAccount(dto, user));

        assertSame(original, thrown);
        verify(webhookService, never()).resolveItemAfterConflict(any());
        verify(webhookService, times(1)).saveItem(itemResponse, user);
    }

    @Test
    @DisplayName("startAccount - Corrida no unique do item repete a persistencia de forma idempotente")
    void startAccount_uniqueViolationOwnItem_retriesPersistence() {
        SaveItemDTO dto = new SaveItemDTO("item-123");
        User user = new User();
        ItemResponse itemResponse = mock(ItemResponse.class);
        when(itemResponse.getId()).thenReturn("item-123");
        Item mockItem = new Item();
        when(webhookService.fetchItem(dto, user)).thenReturn(itemResponse);
        when(webhookService.fetchAccounts("item-123")).thenReturn(List.of());
        when(webhookService.saveItem(itemResponse, user))
                .thenThrow(itemUniqueViolation())
                .thenReturn(mockItem);

        pluggyService.startAccount(dto, user);

        verify(webhookService).resolveItemAfterConflict("item-123");
        verify(webhookService, times(2)).saveItem(itemResponse, user);
        verify(itemRepository).save(mockItem);
        assertNotNull(mockItem);
    }

    @Test
    @DisplayName("startAccount - Item ja vinculado a outro usuario resulta em 409 e nada e gravado")
    void startAccount_uniqueViolationOtherUser_throwsConflict() {
        SaveItemDTO dto = new SaveItemDTO("item-123");
        User user = new User();
        ItemResponse itemResponse = mock(ItemResponse.class);
        when(itemResponse.getId()).thenReturn("item-123");
        when(webhookService.fetchItem(dto, user)).thenReturn(itemResponse);
        when(webhookService.fetchAccounts("item-123")).thenReturn(List.of());
        when(webhookService.saveItem(itemResponse, user))
                .thenThrow(itemUniqueViolation());
        doThrow(new com.example.financas.shared.exception.ConflictException("x"))
                .when(webhookService).resolveItemAfterConflict("item-123");

        assertThrows(com.example.financas.shared.exception.ConflictException.class,
                () -> pluggyService.startAccount(dto, user));

        verify(webhookService, times(1)).saveItem(itemResponse, user);
        verify(webhookService, never()).saveTransactions(any(), anyList());
    }

    @Test
    @DisplayName("startAccount - Item de outro usuario nao chega a buscar contas")
    void startAccount_forbidden_stopsBeforeFetchingAccounts() {
        SaveItemDTO dto = new SaveItemDTO("item-123");
        User user = new User();
        when(webhookService.fetchItem(dto, user)).thenThrow(new ForbiddenException("x"));

        assertThrows(ForbiddenException.class, () -> pluggyService.startAccount(dto, user));

        verify(webhookService, never()).fetchAccounts(any());
    }

    @Test
    @DisplayName("update - Deve atualizar contas e transacoes quando o evento for item/updated")
    void update_ItemUpdated_Success() {
        Item item = itemOf(UUID.randomUUID());
        when(itemRepository.findByPluggyItemId("item-123")).thenReturn(Optional.of(item));

        pluggyService.process(PluggyWebhookEvent.ITEM_UPDATED, "item-123");

        assertEquals(ItemStatus.UPDATED, item.getStatus());
        verify(webhookService).saveAccounts(anyList(), eq(item));
        verify(itemRepository, times(1)).save(item);
    }

    @Test
    @DisplayName("update - Deve apenas alterar status para ERROR quando o evento for item/error")
    void update_ItemError_Success() {

        Item item = itemOf(UUID.randomUUID());

        when(itemRepository.findByPluggyItemId("item-123")).thenReturn(Optional.of(item));

        pluggyService.process(PluggyWebhookEvent.ITEM_ERROR, "item-123");

        assertEquals(ItemStatus.ERROR, item.getStatus());
        verifyNoInteractions(webhookService);
        verify(itemRepository, times(1)).save(item);
    }

    @Test
    @DisplayName("update - Deve lancar NotFoundException se o Item nao existir no banco local")
    void update_ItemNotFound_ThrowsException() {
        when(itemRepository.findByPluggyItemId("item-inexistente")).thenReturn(Optional.empty());

        assertThrows(NotFoundException.class, () -> pluggyService.process(PluggyWebhookEvent.ITEM_UPDATED, "item-inexistente"));
        verify(itemRepository, never()).save(any());
    }

    @Test
    @DisplayName("process - item/deleted desconecta localmente, inativa contas e nao chama a Pluggy")
    void process_itemDeleted_marcaDesconectado() {
        Item item = itemOf(UUID.randomUUID());
        item.setDisconnectPendingAt(java.time.Instant.EPOCH);
        AccountEntity account = new AccountEntity();
        when(itemRepository.findByPluggyItemId("item-123")).thenReturn(Optional.of(item));
        when(accountRepository.findByItem(item)).thenReturn(List.of(account));
        when(clock.instant()).thenReturn(java.time.Instant.parse("2026-12-20T12:00:00Z"));

        pluggyService.process(PluggyWebhookEvent.ITEM_DELETED, "item-123");

        assertNotNull(item.getDisconnectedAt());
        assertNull(item.getDisconnectPendingAt());
        assertFalse(account.isActive());
        verifyNoInteractions(webhookService);
    }

    @Test
    @DisplayName("process - item com desconexao pendente nao e sincronizado")
    void process_itemPendente_naoSincroniza() {
        Item item = itemOf(UUID.randomUUID());
        item.setDisconnectPendingAt(java.time.Instant.EPOCH);
        when(itemRepository.findByPluggyItemId("item-123")).thenReturn(Optional.of(item));

        pluggyService.process(PluggyWebhookEvent.TRANSACTIONS_CREATED, "item-123");

        verifyNoInteractions(webhookService);
    }

    @Test
    @DisplayName("process - transactions/created sincroniza o item")
    void process_transactionsCreated_sincroniza() {
        Item item = itemOf(UUID.randomUUID());
        when(itemRepository.findByPluggyItemId("item-123")).thenReturn(Optional.of(item));

        pluggyService.process(PluggyWebhookEvent.TRANSACTIONS_CREATED, "item-123");

        verify(webhookService).fetchAccounts("item-123");
    }

    @Test
    @DisplayName("process - item/waiting_user_input grava o status do enum")
    void process_waitingUserInput_gravaStatus() {
        Item item = itemOf(UUID.randomUUID());
        when(itemRepository.findByPluggyItemId("item-123")).thenReturn(Optional.of(item));

        pluggyService.process(PluggyWebhookEvent.ITEM_WAITING_USER_INPUT, "item-123");

        assertEquals(ItemStatus.WAITING_USER_INPUT, item.getStatus());
    }

    @Test
    @DisplayName("process - dono bloqueado nao e sincronizado")
    void process_donoBloqueado_naoSincroniza() {
        when(itemRepository.findByPluggyItemId("item-123")).thenReturn(Optional.of(itemOf(UUID.randomUUID())));
        when(itemRepository.isOwnerBlocked("item-123")).thenReturn(true);

        pluggyService.process(PluggyWebhookEvent.ITEM_UPDATED, "item-123");

        verifyNoInteractions(webhookService);
    }

    @Test
    @DisplayName("process - transactions/deleted marca os ids, sem repetidos nem vazios, como o dono")
    void process_transactionsDeleted_marcaComoDono() {
        UUID ownerId = UUID.randomUUID();
        when(itemRepository.findByPluggyItemId("item-123")).thenReturn(Optional.of(itemOf(ownerId)));
        java.time.Instant now = java.time.Instant.parse("2026-03-10T00:00:00Z");
        when(clock.instant()).thenReturn(now);
        AtomicReference<DbContext.Resolved> seen = new AtomicReference<>();
        when(transactionsRepository.markRemoved("item-123", List.of("a", "b"), now)).thenAnswer(inv -> {
            seen.set(DbContext.resolve().orElse(null));
            return 2;
        });

        pluggyService.process(PluggyWebhookEvent.TRANSACTIONS_DELETED, "item-123",
                java.util.Arrays.asList("a", null, " ", "b", "a"));

        verify(transactionsRepository).markRemoved("item-123", List.of("a", "b"), now);
        assertEquals(ownerId, seen.get().userId());
        assertFalse(seen.get().system());
        verifyNoInteractions(webhookService);
    }

    @Test
    @DisplayName("process - transactions/deleted vale tambem para dono bloqueado")
    void process_transactionsDeletedDonoBloqueado_marca() {
        when(itemRepository.findByPluggyItemId("item-123")).thenReturn(Optional.of(itemOf(UUID.randomUUID())));
        org.mockito.Mockito.lenient().when(itemRepository.isOwnerBlocked("item-123")).thenReturn(true);
        when(clock.instant()).thenReturn(java.time.Instant.EPOCH);

        pluggyService.process(PluggyWebhookEvent.TRANSACTIONS_DELETED, "item-123", List.of("a"));

        verify(transactionsRepository).markRemoved("item-123", List.of("a"), java.time.Instant.EPOCH);
    }

    @Test
    @DisplayName("process - transactions/deleted processa muitos ids em lotes numa transacao")
    void process_transactionsDeleted_emLotes() {
        when(itemRepository.findByPluggyItemId("item-123")).thenReturn(Optional.of(itemOf(UUID.randomUUID())));
        when(clock.instant()).thenReturn(java.time.Instant.EPOCH);
        List<String> ids = java.util.stream.IntStream.range(0, PluggyService.REMOVAL_BATCH_SIZE + 1)
                .mapToObj(i -> "t" + i).toList();

        pluggyService.process(PluggyWebhookEvent.TRANSACTIONS_DELETED, "item-123", ids);

        verify(transactionsRepository).markRemoved("item-123",
                ids.subList(0, PluggyService.REMOVAL_BATCH_SIZE), java.time.Instant.EPOCH);
        verify(transactionsRepository).markRemoved("item-123",
                ids.subList(PluggyService.REMOVAL_BATCH_SIZE, ids.size()), java.time.Instant.EPOCH);
        verify(transactionManager, times(1)).commit(any());
    }

    @Test
    @DisplayName("process - transactions/deleted sem ids nao altera nada")
    void process_transactionsDeletedSemIds_naoAltera() {
        when(itemRepository.findByPluggyItemId("item-123")).thenReturn(Optional.of(itemOf(UUID.randomUUID())));

        pluggyService.process(PluggyWebhookEvent.TRANSACTIONS_DELETED, "item-123", null);
        pluggyService.process(PluggyWebhookEvent.TRANSACTIONS_DELETED, "item-123", List.of());

        verifyNoInteractions(transactionsRepository, webhookService);
    }
}
