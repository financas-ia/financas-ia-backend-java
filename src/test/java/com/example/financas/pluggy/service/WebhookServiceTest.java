package com.example.financas.pluggy.service;

import ai.pluggy.client.PluggyApiService;
import ai.pluggy.client.PluggyClient;
import ai.pluggy.client.response.*;
import com.example.financas.shared.exception.ConflictException;
import com.example.financas.shared.exception.ExternalServiceException;
import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.shared.exception.dto.BadRequestException;
import com.example.financas.pluggy.domain.PluggyCustomV2Api;
import com.example.financas.pluggy.domain.PluggyTransactionsPage;
import com.example.financas.pluggy.domain.dto.SaveItemDTO;
import com.example.financas.pluggy.domain.entity.Transactions;
import org.mockito.ArgumentCaptor;
import java.math.BigDecimal;
import java.util.Map;
import java.time.LocalDate;
import com.example.financas.pluggy.domain.entity.AccountEntity;
import com.example.financas.pluggy.domain.entity.Item;
import com.example.financas.pluggy.repository.AccountRepository;
import com.example.financas.pluggy.repository.ItemRepository;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.repository.UserRepository;
import okhttp3.ResponseBody;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import retrofit2.Call;
import retrofit2.Response;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class WebhookServiceTest {

    @Mock
    private PluggyClient pluggyClient;

    @Mock
    private PluggyApiService apiServiceMock;

    @Mock
    private PluggyApiFactory pluggyApiFactory;

    @Spy
    private PluggyTransactionMapper transactionMapper = new PluggyTransactionMapper(name -> {
        com.example.financas.category.domain.entity.Category c = new com.example.financas.category.domain.entity.Category();
        c.setId(com.example.financas.category.domain.entity.Category.OTHERS_ID);
        return c;
    });

    @Mock
    private PluggyTransactionStore transactionStore;

    @Mock
    private AccountRepository accountRepository;

    @Mock
    private ItemRepository itemRepository;

    @Mock
    private UserRepository userRepository;

    @InjectMocks
    private WebhookService webhookService;

    private PluggyCustomV2Api v2Api;

    @BeforeEach
    void setUp() {
        lenient().when(pluggyClient.service()).thenReturn(apiServiceMock);
        webhookService.retryBackoffMillis = 0;
        v2Api = mock(PluggyCustomV2Api.class);
        lenient().when(pluggyApiFactory.v2Api()).thenReturn(v2Api);
    }

    private ItemResponse itemResponse(String clientUserId) {
        ItemResponse itemResponse = mock(ItemResponse.class);
        when(itemResponse.getClientUserId()).thenReturn(clientUserId);
        return itemResponse;
    }

    @SuppressWarnings("unchecked")
    private void stubGetItem(String itemId, Response<ItemResponse> response) throws IOException {
        Call<ItemResponse> callMock = mock(Call.class);
        when(apiServiceMock.getItem(itemId)).thenReturn(callMock);
        when(callMock.execute()).thenReturn(response);
    }

    @Test
    @DisplayName("fetchItem - Item do proprio usuario e devolvido")
    void fetchItem_ownItem_returnsItem() throws IOException {
        User user = new User();
        user.setId(UUID.randomUUID());
        ItemResponse resp = itemResponse(user.getId().toString());
        stubGetItem("item-123", Response.success(resp));

        assertSame(resp, webhookService.fetchItem(new SaveItemDTO("item-123"), user));
    }

    @Test
    @DisplayName("fetchItem - Item de outro usuario lanca NotFoundException")
    void fetchItem_otherUser_throwsNotFound() throws IOException {
        stubGetItem("item-123", Response.success(itemResponse(UUID.randomUUID().toString())));
        User other = new User();
        other.setId(UUID.randomUUID());

        assertThrows(NotFoundException.class, () -> webhookService.fetchItem(new SaveItemDTO("item-123"), other));
    }

    @Test
    @DisplayName("fetchItem - Sem clientUserId lanca BadRequestException")
    void fetchItem_noClientUserId_throwsBadRequest() throws IOException {
        stubGetItem("item-123", Response.success(itemResponse(null)));
        User user = new User();
        user.setId(UUID.randomUUID());

        assertThrows(BadRequestException.class, () -> webhookService.fetchItem(new SaveItemDTO("item-123"), user));
    }

    @Test
    @DisplayName("fetchItem - Item inexistente na Pluggy (404) lanca NotFoundException")
    void fetchItem_pluggy404_throwsNotFound() throws IOException {
        stubGetItem("item-123", Response.error(404, ResponseBody.create(null, "nope")));
        User user = new User();
        user.setId(UUID.randomUUID());

        assertThrows(NotFoundException.class, () -> webhookService.fetchItem(new SaveItemDTO("item-123"), user));
    }

    @Test
    @DisplayName("fetchItem - Pluggy fora do ar lanca ExternalServiceException sem repassar o corpo")
    void fetchItem_pluggyDown_throwsExternal() throws IOException {
        stubGetItem("item-123", Response.error(503, ResponseBody.create(null, "corpo-interno")));
        User user = new User();
        user.setId(UUID.randomUUID());

        ExternalServiceException e = assertThrows(ExternalServiceException.class,
                () -> webhookService.fetchItem(new SaveItemDTO("item-123"), user));
        assertFalse(e.getMessage().contains("corpo-interno"));
    }

    @Test
    @DisplayName("saveItem - Vincula o item ao usuario e salva")
    void saveItem_success_savesItemForUser() {
        UUID userId = UUID.randomUUID();
        User user = new User();
        user.setId(userId);
        ItemResponse itemResponse = mock(ItemResponse.class);
        Connector connector = mock(Connector.class);
        when(itemResponse.getId()).thenReturn("item-123");
        when(itemResponse.getStatus()).thenReturn(ItemStatus.UPDATED);
        when(itemResponse.getConnector()).thenReturn(connector);
        when(connector.getName()).thenReturn("Banco Itaú");
        when(connector.getImageUrl()).thenReturn("http://image.png");
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(itemRepository.saveAndFlush(any(Item.class))).thenAnswer(i -> i.getArguments()[0]);

        Item result = webhookService.saveItem(itemResponse, user);

        assertEquals("item-123", result.getPluggyItemId());
        assertEquals("Banco Itaú", result.getInstitutionName());
        assertEquals(user, result.getUser());
        assertFalse(result.isSandbox());
    }

    @Test
    void saveItem_sandboxConnector_marksItem() {
        User user = new User();
        user.setId(UUID.randomUUID());
        ItemResponse response = itemResponseFor("item-123");
        when(response.getConnector().getIsSandbox()).thenReturn(true);
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
        when(itemRepository.saveAndFlush(any(Item.class))).thenAnswer(i -> i.getArguments()[0]);

        assertTrue(webhookService.saveItem(response, user).isSandbox());
    }

    private ItemResponse itemResponseFor(String pluggyId) {
        ItemResponse itemResponse = mock(ItemResponse.class);
        Connector connector = mock(Connector.class);
        when(itemResponse.getId()).thenReturn(pluggyId);
        lenient().when(itemResponse.getStatus()).thenReturn(ItemStatus.UPDATED);
        lenient().when(itemResponse.getConnector()).thenReturn(connector);
        return itemResponse;
    }

    @Test
    @DisplayName("saveItem - Item ja existente do mesmo usuario e reaproveitado, sem criar outro")
    void saveItem_existingOwnItem_reusesIt() {
        User user = new User();
        user.setId(UUID.randomUUID());
        Item existing = new Item();
        existing.setId(UUID.randomUUID());
        existing.setUser(user);
        existing.setPluggyItemId("item-123");
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
        when(itemRepository.findByPluggyItemId("item-123")).thenReturn(Optional.of(existing));
        when(itemRepository.saveAndFlush(any(Item.class))).thenAnswer(i -> i.getArguments()[0]);

        Item result = webhookService.saveItem(itemResponseFor("item-123"), user);

        assertSame(existing, result);
    }

    @Test
    @DisplayName("saveItem - Item de outro usuario lanca ConflictException")
    void saveItem_itemOfOtherUser_throwsConflict() {
        User user = new User();
        user.setId(UUID.randomUUID());
        User other = new User();
        other.setId(UUID.randomUUID());
        Item existing = new Item();
        existing.setId(UUID.randomUUID());
        existing.setUser(other);
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
        when(itemRepository.findByPluggyItemId("item-123")).thenReturn(Optional.of(existing));

        assertThrows(ConflictException.class, () -> webhookService.saveItem(itemResponseFor("item-123"), user));
        verify(itemRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("resolveItemAfterConflict - Item invisivel (de outro usuario) vira 409; visivel passa")
    void resolveItemAfterConflict_invisibleThrowsConflict_visiblePasses() {
        when(itemRepository.findByPluggyItemId("mine")).thenReturn(Optional.of(new Item()));
        when(itemRepository.findByPluggyItemId("theirs")).thenReturn(Optional.empty());

        assertDoesNotThrow(() -> webhookService.resolveItemAfterConflict("mine"));
        assertThrows(ConflictException.class, () -> webhookService.resolveItemAfterConflict("theirs"));
    }

    @Test
    @SuppressWarnings("unchecked")
    @DisplayName("fetchAccounts - Devolve as contas; erro da Pluggy vira ExternalServiceException")
    void fetchAccounts_successAndError() throws IOException {
        Account acc = mock(Account.class);
        AccountsResponse ok = mock(AccountsResponse.class);
        when(ok.getResults()).thenReturn(List.of(acc));
        Call<AccountsResponse> okCall = mock(Call.class);
        when(apiServiceMock.getAccounts("ok")).thenReturn(okCall);
        when(okCall.execute()).thenReturn(Response.success(ok));
        Call<AccountsResponse> errCall = mock(Call.class);
        when(apiServiceMock.getAccounts("err")).thenReturn(errCall);
        when(errCall.execute()).thenReturn(Response.error(500, ResponseBody.create(null, "fail")));

        assertEquals(List.of(acc), webhookService.fetchAccounts("ok"));
        assertThrows(ExternalServiceException.class, () -> webhookService.fetchAccounts("err"));
    }

    @Test
    @SuppressWarnings("unchecked")
    @DisplayName("fetchAccounts - Corpo sem resultados (null) vira ExternalServiceException")
    void fetchAccounts_nullResults_throwsExternal() throws IOException {
        AccountsResponse empty = mock(AccountsResponse.class);
        when(empty.getResults()).thenReturn(null);
        Call<AccountsResponse> call = mock(Call.class);
        when(apiServiceMock.getAccounts("item-123")).thenReturn(call);
        when(call.execute()).thenReturn(Response.success(empty));

        assertThrows(ExternalServiceException.class, () -> webhookService.fetchAccounts("item-123"));
    }

    @SuppressWarnings("unchecked")
    private static Call<PluggyTransactionsPage> callOf(Response<PluggyTransactionsPage> response) throws IOException {
        Call<PluggyTransactionsPage> call = mock(Call.class);
        when(call.execute()).thenReturn(response);
        return call;
    }

    private static Call<PluggyTransactionsPage> errorCall(int status) throws IOException {
        return callOf(Response.error(status, ResponseBody.create(null, "x")));
    }

    private void stubFirst(String accountId, String dateFrom, PluggyTransactionsPage body) throws IOException {
        Call<PluggyTransactionsPage> call = callOf(Response.success(body));
        when(v2Api.getTransactions(UUID.fromString(accountId), dateFrom)).thenReturn(call);
    }

    private void stubNext(String next, PluggyTransactionsPage body) throws IOException {
        Call<PluggyTransactionsPage> call = callOf(Response.success(body));
        when(v2Api.getNextTransactions("/v2/transactions" + next)).thenReturn(call);
    }

    private static PluggyTransactionsPage pageOf(String next, Transaction... items) {
        PluggyTransactionsPage body = new PluggyTransactionsPage();
        body.setNext(next);
        body.setResults(List.of(items));
        return body;
    }

    private Transaction debit(String id) {
        return pluggyTransaction(id, -1.0, "2026-03-10T10:00:00.000Z", "Food", TransactionType.DEBIT);
    }

    @Test
    @DisplayName("fetchTransactions - Indexa por id da conta na Pluggy")
    void fetchTransactions_success_keyedByAccountId() throws IOException {
        String id = UUID.randomUUID().toString();
        Transaction t = debit("t1");
        stubFirst(id, null, pageOf(null, t));

        assertEquals(Map.of(id, List.of(t)), webhookService.fetchTransactions(List.of(id), null));
        verify(v2Api, never()).getNextTransactions(any());
    }

    @Test
    @DisplayName("fetchTransactions - Conta com 3 paginas traz todas as transacoes, seguindo o next recebido")
    void fetchTransactions_threePages_returnsAll() throws IOException {
        String id = UUID.randomUUID().toString();
        Transaction t1 = debit("t1");
        Transaction t2 = debit("t2");
        Transaction t3 = debit("t3");
        stubFirst(id, null, pageOf("?accountId=x&after=c1", t1));
        stubNext("?accountId=x&after=c1", pageOf("?accountId=x&after=c2", t2));
        stubNext("?accountId=x&after=c2", pageOf(null, t3));

        assertEquals(List.of(t1, t2, t3), webhookService.fetchTransactions(List.of(id), null).get(id));
    }

    @Test
    @DisplayName("fetchTransactions - Sincronizacao incremental envia a data inicial na primeira pagina")
    void fetchTransactions_withFrom_passesDateFrom() throws IOException {
        String id = UUID.randomUUID().toString();
        Transaction t1 = debit("t1");
        stubFirst(id, "2026-02-01", pageOf("?after=c1", t1));
        stubNext("?after=c1", pageOf(null));

        assertEquals(List.of(t1), webhookService.fetchTransactions(List.of(id), LocalDate.of(2026, 2, 1)).get(id));
    }

    @Test
    @DisplayName("fetchTransactions - 429 em pagina seguinte repete so aquela pagina")
    void fetchTransactions_429OnNextPage_retriesThatPage() throws IOException {
        String id = UUID.randomUUID().toString();
        Transaction t1 = debit("t1");
        Transaction t2 = debit("t2");
        stubFirst(id, null, pageOf("?after=c1", t1));
        Call<PluggyTransactionsPage> limited = errorCall(429);
        Call<PluggyTransactionsPage> ok = callOf(Response.success(pageOf(null, t2)));
        when(v2Api.getNextTransactions("/v2/transactions?after=c1")).thenReturn(limited, ok);

        assertEquals(List.of(t1, t2), webhookService.fetchTransactions(List.of(id), null).get(id));
        verify(v2Api, times(1)).getTransactions(any(), any());
        verify(v2Api, times(2)).getNextTransactions(any());
    }

    @Test
    @DisplayName("fetchTransactions - 429 e 503 persistentes esgotam as tentativas e falham com ExternalServiceException")
    void fetchTransactions_persistentTransientError_failsAfterMaxAttempts() throws IOException {
        for (int status : new int[]{429, 503}) {
            String id = UUID.randomUUID().toString();
            Call<PluggyTransactionsPage> failing = errorCall(status);
            when(v2Api.getTransactions(UUID.fromString(id), null)).thenReturn(failing);

            assertThrows(ExternalServiceException.class, () -> webhookService.fetchTransactions(List.of(id), null));
            verify(v2Api, times(3)).getTransactions(UUID.fromString(id), null);
        }
    }

    @Test
    @DisplayName("fetchTransactions - Erro 4xx (nao 429) nao e repetido")
    void fetchTransactions_clientError_noRetry() throws IOException {
        String id = UUID.randomUUID().toString();
        Call<PluggyTransactionsPage> failing = errorCall(400);
        when(v2Api.getTransactions(UUID.fromString(id), null)).thenReturn(failing);

        assertThrows(ExternalServiceException.class, () -> webhookService.fetchTransactions(List.of(id), null));
        verify(v2Api, times(1)).getTransactions(UUID.fromString(id), null);
    }

    @Test
    @DisplayName("fetchTransactions - Falha em pagina seguinte aborta tudo, sem lista parcial")
    void fetchTransactions_nextPageFails_throwsExternal() throws IOException {
        String id = UUID.randomUUID().toString();
        stubFirst(id, null, pageOf("?after=c1", debit("t1")));
        Call<PluggyTransactionsPage> failing = errorCall(400);
        when(v2Api.getNextTransactions(any())).thenReturn(failing);

        assertThrows(ExternalServiceException.class, () -> webhookService.fetchTransactions(List.of(id), null));
    }

    @Test
    @DisplayName("fetchTransactions - next repetido e abortado")
    void fetchTransactions_repeatedNext_aborts() throws IOException {
        String id = UUID.randomUUID().toString();
        stubFirst(id, null, pageOf("?after=c1"));
        stubNext("?after=c1", pageOf("?after=c1"));

        assertThrows(ExternalServiceException.class, () -> webhookService.fetchTransactions(List.of(id), null));
        verify(v2Api, times(1)).getNextTransactions(any());
    }

    @Test
    @DisplayName("fetchTransactions - next fora do formato de query string nao e seguido")
    void fetchTransactions_malformedNext_aborts() throws IOException {
        String id = UUID.randomUUID().toString();
        for (String next : List.of("", "https://outro.example/v2/transactions?after=c1", "after=c1")) {
            stubFirst(id, null, pageOf(next));
            assertThrows(ExternalServiceException.class, () -> webhookService.fetchTransactions(List.of(id), null));
        }
        verify(v2Api, never()).getNextTransactions(any());
    }

    @Test
    @DisplayName("fetchTransactions - Resposta sem results e abortada")
    void fetchTransactions_nullResults_aborts() throws IOException {
        String id = UUID.randomUUID().toString();
        stubFirst(id, null, new PluggyTransactionsPage());

        assertThrows(ExternalServiceException.class, () -> webhookService.fetchTransactions(List.of(id), null));
    }

    @Test
    @DisplayName("fetchTransactions - Paginacao que nunca termina e abortada no limite de paginas")
    void fetchTransactions_runawayPagination_aborts() throws IOException {
        String id = UUID.randomUUID().toString();
        stubFirst(id, null, pageOf("?after=0"));
        AtomicInteger cursor = new AtomicInteger();
        when(v2Api.getNextTransactions(any()))
                .thenAnswer(i -> callOf(Response.success(pageOf("?after=" + cursor.incrementAndGet()))));

        assertThrows(ExternalServiceException.class, () -> webhookService.fetchTransactions(List.of(id), null));
        verify(v2Api, times(WebhookService.MAX_PAGES - 1)).getNextTransactions(any());
    }

    @Test
    @DisplayName("fetchTransactions - Id de conta fora do formato UUID vira ExternalServiceException")
    void fetchTransactions_invalidUuid_throwsExternal() {
        assertThrows(ExternalServiceException.class, () -> webhookService.fetchTransactions(List.of("nao-e-uuid"), null));
        verifyNoInteractions(v2Api);
    }

    @Test
    @DisplayName("saveAccounts - Cria contas novas")
    void saveAccounts_newAccount_savesIt() {
        Item item = new Item();
        Account accResponse = mock(Account.class);
        when(accResponse.getBalance()).thenReturn(150.0);
        when(accResponse.getNumber()).thenReturn("12345");
        when(accResponse.getCurrencyCode()).thenReturn("BRL");
        when(accResponse.getName()).thenReturn("Conta Corrente");
        when(accResponse.getId()).thenReturn("acc-pluggy-1");
        when(accountRepository.findByIds(List.of("acc-pluggy-1"))).thenReturn(List.of());
        when(accountRepository.saveAll(anyList())).thenAnswer(i -> i.getArguments()[0]);

        List<AccountEntity> result = webhookService.saveAccounts(List.of(accResponse), item);

        assertEquals(1, result.size());
        assertEquals("acc-pluggy-1", result.get(0).getPluggyAccountId());
        assertSame(item, result.get(0).getItem());
    }

    @Test
    @DisplayName("saveAccounts - Atualiza o saldo de conta existente")
    void saveAccounts_existingAccount_updatesBalance() {
        Account accResponse = mock(Account.class);
        when(accResponse.getId()).thenReturn("acc-pluggy-1");
        when(accResponse.getBalance()).thenReturn(500.0);
        when(accResponse.getCurrencyCode()).thenReturn("BRL");
        AccountEntity existingAcc = new AccountEntity();
        existingAcc.setPluggyAccountId("acc-pluggy-1");
        when(accountRepository.findByIds(List.of("acc-pluggy-1"))).thenReturn(List.of(existingAcc));
        when(accountRepository.saveAll(anyList())).thenAnswer(i -> i.getArguments()[0]);

        webhookService.saveAccounts(List.of(accResponse), new Item());

        assertEquals(0, existingAcc.getBalance().compareTo(new BigDecimal("500")));
    }

    @Test
    @DisplayName("saveAccounts - Conta que sumiu da Pluggy fica inativa e a existente e reativada")
    void saveAccounts_vanishedAccount_becomesInactive() {
        Item item = new Item();
        item.setId(UUID.randomUUID());
        Account accResponse = mock(Account.class);
        when(accResponse.getId()).thenReturn("kept");
        when(accResponse.getBalance()).thenReturn(10.005);
        when(accResponse.getCurrencyCode()).thenReturn("BRL");
        AccountEntity kept = new AccountEntity();
        kept.setPluggyAccountId("kept");
        kept.setActive(false);
        AccountEntity gone = new AccountEntity();
        gone.setPluggyAccountId("gone");
        when(accountRepository.findByIds(List.of("kept"))).thenReturn(List.of(kept));
        when(accountRepository.saveAll(anyList())).thenAnswer(i -> i.getArguments()[0]);
        when(accountRepository.findByItem(item)).thenReturn(List.of(kept, gone));

        webhookService.saveAccounts(List.of(accResponse), item);

        assertTrue(kept.isActive());
        assertFalse(gone.isActive());
        assertEquals(new BigDecimal("10.01"), kept.getBalance());
    }

    @Test
    @DisplayName("saveAccounts - Lista vazia da Pluggy nao inativa as contas existentes")
    void saveAccounts_emptyListWithPersistedItem_keepsAccountsActive() {
        Item item = new Item();
        item.setId(UUID.randomUUID());

        assertTrue(webhookService.saveAccounts(List.of(), item).isEmpty());

        verify(accountRepository, never()).findByItem(any());
        verify(accountRepository, never()).saveAll(anyList());
    }

    @Test
    @DisplayName("saveAccounts - Lista vazia nao toca o banco")
    void saveAccounts_empty_doesNothing() {
        assertTrue(webhookService.saveAccounts(List.of(), new Item()).isEmpty());
        verifyNoInteractions(accountRepository);
    }

    private static Account accountOf(String id, String currency) {
        Account a = mock(Account.class);
        when(a.getId()).thenReturn(id);
        when(a.getCurrencyCode()).thenReturn(currency);
        lenient().when(a.getBalance()).thenReturn(10.0);
        lenient().when(a.getType()).thenReturn("BANK");
        return a;
    }

    @Test
    @DisplayName("saveAccounts - So a conta BRL e persistida; a USD e ignorada")
    void saveAccounts_brlAndUsd_persistsOnlyBrl() {
        Account brl = accountOf("brl-1", "BRL");
        Account usd = accountOf("usd-1", "USD");
        when(accountRepository.findByIds(List.of("brl-1", "usd-1"))).thenReturn(List.of());
        when(accountRepository.saveAll(anyList())).thenAnswer(i -> i.getArguments()[0]);

        List<AccountEntity> result = webhookService.saveAccounts(List.of(brl, usd), new Item());

        assertEquals(1, result.size());
        assertEquals("brl-1", result.get(0).getPluggyAccountId());
        assertEquals("BRL", result.get(0).getCurrencyCode());
    }

    @Test
    @DisplayName("saveAccounts - Moeda em minusculas ou com espacos e aceita")
    void saveAccounts_lowercaseOrPaddedBrl_isAccepted() {
        Account lower = accountOf("a", "brl");
        Account padded = accountOf("b", " BRL ");
        when(accountRepository.findByIds(List.of("a", "b"))).thenReturn(List.of());
        when(accountRepository.saveAll(anyList())).thenAnswer(i -> i.getArguments()[0]);

        assertEquals(2, webhookService.saveAccounts(List.of(lower, padded), new Item()).size());
    }

    @Test
    @DisplayName("saveAccounts - Moeda nula ou em branco e ignorada")
    void saveAccounts_nullOrBlankCurrency_isIgnored() {
        Account nul = accountOf("a", null);
        Account blank = accountOf("b", "  ");
        when(accountRepository.findByIds(List.of("a", "b"))).thenReturn(List.of());

        assertTrue(webhookService.saveAccounts(List.of(nul, blank), new Item()).isEmpty());

        verify(accountRepository, never()).saveAll(anyList());
    }

    @Test
    @DisplayName("saveAccounts - Item so com contas nao-BRL nao inativa contas BRL antigas")
    void saveAccounts_onlyNonBrl_keepsOldBrlAccountsActive() {
        Item item = new Item();
        item.setId(UUID.randomUUID());
        Account usd = accountOf("usd-1", "USD");
        when(accountRepository.findByIds(List.of("usd-1"))).thenReturn(List.of());

        assertTrue(webhookService.saveAccounts(List.of(usd), item).isEmpty());

        verify(accountRepository, never()).findByItem(any());
        verify(accountRepository, never()).saveAll(anyList());
    }

    @Test
    @DisplayName("saveAccounts - Conta existente que passa a vir em USD fica inativa")
    void saveAccounts_existingAccountTurnsUsd_becomesInactive() {
        Item item = new Item();
        item.setId(UUID.randomUUID());
        AccountEntity existing = new AccountEntity();
        existing.setPluggyAccountId("acc-1");
        existing.setActive(true);
        BigDecimal balance = new BigDecimal("5.00");
        existing.setBalance(balance);
        Account usd = accountOf("acc-1", "USD");
        when(accountRepository.findByIds(List.of("acc-1"))).thenReturn(List.of(existing));

        webhookService.saveAccounts(List.of(usd), item);

        assertFalse(existing.isActive());
        assertEquals(balance, existing.getBalance());
        verify(accountRepository).saveAll(List.of(existing));
    }

    @Test
    @DisplayName("saveAccounts - Reprocessar o mesmo payload com BRL e USD da o mesmo resultado")
    void saveAccounts_samePayloadTwice_isIdempotent() {
        Account brl = accountOf("brl-1", "BRL");
        Account usd = accountOf("usd-1", "USD");
        AccountEntity entity = new AccountEntity();
        entity.setPluggyAccountId("brl-1");
        when(accountRepository.findByIds(List.of("brl-1", "usd-1"))).thenReturn(List.of(), List.of(entity));
        when(accountRepository.saveAll(anyList())).thenAnswer(i -> i.getArguments()[0]);

        List<AccountEntity> first = webhookService.saveAccounts(List.of(brl, usd), new Item());
        List<AccountEntity> second = webhookService.saveAccounts(List.of(brl, usd), new Item());

        assertEquals(1, first.size());
        assertEquals(1, second.size());
        assertEquals("brl-1", second.get(0).getPluggyAccountId());
    }

    private Transaction pluggyTransaction(String id, Double amount, String date, String category, TransactionType type) {
        Transaction t = new Transaction();
        t.setId(id);
        t.setDescription("desc " + id);
        t.setAmount(amount);
        t.setDate(date);
        t.setCategory(category);
        t.setType(type);
        return t;
    }

    private AccountEntity accountWithPluggyId() {
        AccountEntity acc = new AccountEntity();
        acc.setPluggyAccountId(UUID.randomUUID().toString());
        return acc;
    }

    @SuppressWarnings("unchecked")
    private List<Transactions> capturedUpsert() {
        ArgumentCaptor<List<Transactions>> captor = ArgumentCaptor.forClass(List.class);
        verify(transactionStore).upsert(captor.capture());
        return captor.getValue();
    }

    @Test
    @DisplayName("saveTransactions - Envia ao upsert as validas e ignora sem data/valor/id")
    void saveTransactions_mixed_upsertsOnlyValid() {
        AccountEntity account = accountWithPluggyId();
        Map<String, List<Transaction>> fetched = Map.of(account.getPluggyAccountId(), List.of(
                pluggyTransaction("old", -1.0, "2026-03-10T10:00:00.000Z", "Food", TransactionType.DEBIT),
                pluggyTransaction("new", 10.0, "2026-03-11T10:00:00.000Z", null, TransactionType.CREDIT),
                pluggyTransaction("nodate", 10.0, null, null, TransactionType.CREDIT),
                pluggyTransaction(null, 10.0, "2026-03-11T10:00:00.000Z", null, TransactionType.CREDIT)));

        webhookService.saveTransactions(fetched, List.of(account));

        List<Transactions> saved = capturedUpsert();
        assertEquals(2, saved.size());
        Transactions t = saved.get(1);
        assertEquals("new", t.getPluggyTransactionsId());
        assertEquals(com.example.financas.category.domain.entity.Category.OTHERS_ID, t.getCategoryId());
        assertEquals("CREDIT", t.getType());
        assertEquals("03/2026", t.getMonthYear());
        assertSame(account, t.getAccount());
    }

    @Test
    @DisplayName("saveTransactions - Conta CREDIT grava compra negativa e pagamento positivo")
    void saveTransactions_creditAccount_normalizesSign() {
        AccountEntity account = accountWithPluggyId();
        account.setType("CREDIT");
        Map<String, List<Transaction>> fetched = Map.of(account.getPluggyAccountId(), List.of(
                pluggyTransaction("buy", 100.0, "2026-03-10T10:00:00.000Z", "Food", TransactionType.DEBIT),
                pluggyTransaction("pay", -100.0, "2026-03-11T10:00:00.000Z", null, TransactionType.CREDIT)));

        webhookService.saveTransactions(fetched, List.of(account));

        List<Transactions> saved = capturedUpsert();
        assertEquals(new BigDecimal("-100.00"), saved.get(0).getAmount());
        assertEquals("DEBIT", saved.get(0).getType());
        assertEquals(new BigDecimal("100.00"), saved.get(1).getAmount());
        assertEquals("CREDIT", saved.get(1).getType());
    }

    @Test
    @DisplayName("saveTransactions - Lancamento sem type ou descricao nao impede o lote")
    void saveTransactions_missingTypeOrDescription_upsertsAll() {
        AccountEntity account = accountWithPluggyId();
        Transaction noDescription = pluggyTransaction("nodesc", 10.0, "2026-03-11T10:00:00.000Z", null, TransactionType.CREDIT);
        noDescription.setDescription(null);
        Map<String, List<Transaction>> fetched = Map.of(account.getPluggyAccountId(), List.of(
                pluggyTransaction("notype", -1.0, "2026-03-10T10:00:00.000Z", "Food", null),
                noDescription));

        webhookService.saveTransactions(fetched, List.of(account));

        List<Transactions> saved = capturedUpsert();
        assertEquals(2, saved.size());
        assertEquals("DEBIT", saved.get(0).getType());
        assertEquals("Sem descrição", saved.get(1).getDescription());
    }

    @Test
    @DisplayName("saveTransactions - Sem contas nao grava")
    void saveTransactions_noAccounts_doesNothing() {
        webhookService.saveTransactions(Map.of(), List.of());

        verifyNoInteractions(transactionStore);
    }

    @Test
    @DisplayName("saveTransactions - Nada a gravar nao chama o upsert")
    void saveTransactions_nothing_doesNotUpsert() {
        AccountEntity account = accountWithPluggyId();

        webhookService.saveTransactions(Map.of(account.getPluggyAccountId(), List.of()), List.of(account));

        verifyNoInteractions(transactionStore);
    }
}
