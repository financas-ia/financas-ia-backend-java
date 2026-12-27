package com.example.financas.pluggy.service;

import ai.pluggy.client.PluggyApiService;
import ai.pluggy.client.PluggyClient;
import ai.pluggy.client.response.ConnectTokenResponse;
import ai.pluggy.client.response.DeleteItemResponse;
import com.example.financas.pluggy.domain.dto.ReconnectItemResponseDTO;
import com.example.financas.pluggy.domain.entity.AccountEntity;
import com.example.financas.pluggy.domain.entity.Item;
import com.example.financas.pluggy.repository.AccountRepository;
import com.example.financas.pluggy.repository.ItemRepository;
import com.example.financas.shared.exception.ConflictException;
import com.example.financas.shared.exception.ExternalServiceException;
import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.shared.exception.TooManyRequestsException;
import okhttp3.MediaType;
import okhttp3.ResponseBody;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import retrofit2.Call;
import retrofit2.Response;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PluggyItemServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-20T12:00:00Z");

    private ItemRepository itemRepository;
    private AccountRepository accountRepository;
    private PluggyApiService api;
    private PluggyService pluggyService;
    private final com.example.financas.investment.service.InvestmentSyncService investmentSyncService =
            mock(com.example.financas.investment.service.InvestmentSyncService.class);
    private PluggyItemService service;
    private final UUID userId = UUID.randomUUID();
    private final UUID itemId = UUID.randomUUID();
    private Item item;

    @BeforeEach
    void setUp() {
        itemRepository = mock(ItemRepository.class);
        accountRepository = mock(AccountRepository.class);
        PluggyClient client = mock(PluggyClient.class);
        api = mock(PluggyApiService.class);
        when(client.service()).thenReturn(api);
        pluggyService = mock(PluggyService.class);
        PlatformTransactionManager tm = mock(PlatformTransactionManager.class);
        when(tm.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        service = new PluggyItemService(itemRepository, accountRepository, client, pluggyService, investmentSyncService,
                Clock.fixed(NOW, ZoneOffset.UTC), tm, "", "", Duration.ofMinutes(5));
        item = new Item();
        item.setId(itemId);
        item.setPluggyItemId("pl-1");
        when(itemRepository.findByIdAndUserId(itemId, userId)).thenReturn(Optional.of(item));
    }

    @SuppressWarnings("unchecked")
    private void deleteReturns(Response<DeleteItemResponse> response) throws Exception {
        Call<DeleteItemResponse> call = mock(Call.class);
        when(call.execute()).thenReturn(response);
        when(api.deleteItem("pl-1")).thenReturn(call);
    }

    @Test
    void disconnect_sucesso_marcaItemEInativaContas() throws Exception {
        deleteReturns(Response.success(mock(DeleteItemResponse.class)));
        AccountEntity account = new AccountEntity();
        when(accountRepository.findByItem(item)).thenReturn(List.of(account));

        service.disconnect(itemId, userId);

        assertEquals(NOW, item.getDisconnectedAt());
        assertFalse(account.isActive());
        verify(accountRepository).saveAll(List.of(account));
    }

    @Test
    void disconnect_pluggy404_concluiLocalmente() throws Exception {
        deleteReturns(Response.error(404, ResponseBody.create("", MediaType.parse("application/json"))));
        when(accountRepository.findByItem(item)).thenReturn(List.of());

        service.disconnect(itemId, userId);

        assertEquals(NOW, item.getDisconnectedAt());
    }

    @Test
    void disconnect_pluggyErro_lanca502SemAlterar() throws Exception {
        deleteReturns(Response.error(400, ResponseBody.create("", MediaType.parse("application/json"))));

        assertThrows(ExternalServiceException.class, () -> service.disconnect(itemId, userId));

        assertNull(item.getDisconnectedAt());
        verify(itemRepository, never()).save(any());
    }

    @Test
    void disconnect_itemAlheio_lancaNotFound() {
        UUID other = UUID.randomUUID();
        when(itemRepository.findByIdAndUserId(other, userId)).thenReturn(Optional.empty());
        assertThrows(NotFoundException.class, () -> service.disconnect(other, userId));
        verifyNoInteractions(api);
    }

    @Test
    void disconnect_jaDesconectado_naoChamaPluggy() {
        item.setDisconnectedAt(NOW);
        service.disconnect(itemId, userId);
        verifyNoInteractions(api);
    }

    @Test
    void disconnectOrMarkPending_falhaNaPluggy_marcaPendenteEContaTentativa() throws Exception {
        deleteReturns(Response.error(500, ResponseBody.create("", MediaType.parse("application/json"))));

        service.disconnectOrMarkPending(itemId, userId);

        assertNull(item.getDisconnectedAt());
        assertEquals(NOW, item.getDisconnectPendingAt());
        assertEquals(1, item.getDisconnectAttempts());
        verify(itemRepository).save(item);
    }

    @Test
    void disconnectOrMarkPending_sucesso_desconectaSemPendencia() throws Exception {
        deleteReturns(Response.success(mock(DeleteItemResponse.class)));
        when(accountRepository.findByItem(item)).thenReturn(List.of());

        service.disconnectOrMarkPending(itemId, userId);

        assertEquals(NOW, item.getDisconnectedAt());
        assertNull(item.getDisconnectPendingAt());
    }

    @Test
    void retryPendingDisconnect_sucesso_concluiELimpaPendencia() throws Exception {
        item.setDisconnectPendingAt(NOW.minusSeconds(900));
        item.setDisconnectAttempts(1);
        when(itemRepository.findById(itemId)).thenReturn(Optional.of(item));
        deleteReturns(Response.success(mock(DeleteItemResponse.class)));
        AccountEntity account = new AccountEntity();
        when(accountRepository.findByItem(item)).thenReturn(List.of(account));

        service.retryPendingDisconnect(itemId, 5);

        assertEquals(NOW, item.getDisconnectedAt());
        assertNull(item.getDisconnectPendingAt());
        assertFalse(account.isActive());
    }

    @Test
    void retryPendingDisconnect_falha_somaTentativaEMantemPendente() throws Exception {
        item.setDisconnectPendingAt(NOW.minusSeconds(900));
        item.setDisconnectAttempts(1);
        when(itemRepository.findById(itemId)).thenReturn(Optional.of(item));
        deleteReturns(Response.error(500, ResponseBody.create("", MediaType.parse("application/json"))));

        service.retryPendingDisconnect(itemId, 5);

        assertNull(item.getDisconnectedAt());
        assertEquals(2, item.getDisconnectAttempts());
        assertNotNull(item.getDisconnectPendingAt());
    }

    @Test
    void retryPendingDisconnect_itemNaoPendente_naoChamaPluggy() {
        when(itemRepository.findById(itemId)).thenReturn(Optional.of(item));

        service.retryPendingDisconnect(itemId, 5);

        verifyNoInteractions(api);
    }

    @Test
    void sync_dentroDoIntervalo_lanca429ComRetryAfter() {
        item.setLastSyncedAt(NOW.minusSeconds(60));

        TooManyRequestsException e = assertThrows(TooManyRequestsException.class, () -> service.sync(itemId, userId));

        assertTrue(e.getRetryAfterSeconds() >= 240 && e.getRetryAfterSeconds() <= 242);
        verify(pluggyService, never()).syncItem(any());
    }

    @Test
    void sync_aposIntervalo_sincroniza() {
        item.setLastSyncedAt(NOW.minus(Duration.ofMinutes(6)));
        service.sync(itemId, userId);
        verify(pluggyService).syncItem("pl-1");
    }

    @Test
    void sync_nuncaSincronizado_sincroniza() {
        service.sync(itemId, userId);
        verify(pluggyService).syncItem("pl-1");
    }

    @Test
    void sync_itemDesconectado_lancaConflict() {
        item.setDisconnectedAt(NOW);
        assertThrows(ConflictException.class, () -> service.sync(itemId, userId));
    }

    private com.example.financas.user.domain.entity.User owner() {
        com.example.financas.user.domain.entity.User owner = new com.example.financas.user.domain.entity.User();
        owner.setId(userId);
        return owner;
    }

    @Test
    @SuppressWarnings("unchecked")
    void reconnectToken_itemAtivo_devolveTokenEIdDaPluggy() throws Exception {
        ConnectTokenResponse token = mock(ConnectTokenResponse.class);
        when(token.getAccessToken()).thenReturn("tok-1");
        Call<ConnectTokenResponse> call = mock(Call.class);
        when(call.execute()).thenReturn(Response.success(token));
        when(api.createConnectToken(any())).thenReturn(call);

        ReconnectItemResponseDTO result = service.reconnectToken(itemId, owner());

        assertEquals("tok-1", result.accessToken());
        assertEquals("pl-1", result.pluggyItemId());
    }

    @Test
    void reconnectToken_itemAlheio_lancaNotFoundSemChamarPluggy() {
        assertThrows(NotFoundException.class, () -> service.reconnectToken(UUID.randomUUID(), owner()));
        verifyNoInteractions(api);
    }

    @Test
    void reconnectToken_itemDesconectado_lancaConflict() {
        item.setDisconnectedAt(NOW);
        com.example.financas.user.domain.entity.User owner = new com.example.financas.user.domain.entity.User();
        owner.setId(userId);
        assertThrows(ConflictException.class, () -> service.reconnectToken(itemId, owner));
    }

    @Test
    void sync_itemAlheio_lancaNotFound() {
        assertThrows(NotFoundException.class, () -> service.sync(UUID.randomUUID(), userId));
    }
}
