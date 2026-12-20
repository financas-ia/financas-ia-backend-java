package com.example.financas.pluggy.service;

import ai.pluggy.client.PluggyApiService;
import ai.pluggy.client.PluggyClient;
import ai.pluggy.client.response.*;
import com.example.financas.shared.exception.ExternalServiceException;
import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.shared.exception.dto.BadRequestException;
import com.example.financas.pluggy.domain.PluggyCustomV2Api;
import com.example.financas.pluggy.domain.dto.SaveItemDTO;
import com.example.financas.pluggy.domain.entity.Transactions;
import org.mockito.ArgumentCaptor;
import java.math.BigDecimal;
import java.util.Map;
import java.util.Set;
import com.example.financas.pluggy.domain.entity.AccountEntity;
import com.example.financas.pluggy.domain.entity.Item;
import com.example.financas.pluggy.repository.AccountRepository;
import com.example.financas.pluggy.repository.ItemRepository;
import com.example.financas.pluggy.repository.TransactionsRepository;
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
    private PluggyTransactionMapper transactionMapper = new PluggyTransactionMapper();

    @Mock
    private TransactionsRepository transactionsRepository;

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
        when(itemRepository.save(any(Item.class))).thenAnswer(i -> i.getArguments()[0]);

        Item result = webhookService.saveItem(itemResponse, user);

        assertEquals("item-123", result.getPluggyItemId());
        assertEquals("Banco Itaú", result.getInstitutionName());
        assertEquals(user, result.getUser());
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
    private void stubV2(String accountId, Response<TransactionsResponse> response) throws IOException {
        Call<TransactionsResponse> call = mock(Call.class);
        when(call.execute()).thenReturn(response);
        when(v2Api.getTransactionsV2(UUID.fromString(accountId))).thenReturn(call);
    }

    @Test
    @DisplayName("fetchTransactions - Indexa por id da conta na Pluggy")
    void fetchTransactions_success_keyedByAccountId() throws IOException {
        String id = UUID.randomUUID().toString();
        TransactionsResponse body = mock(TransactionsResponse.class);
        Transaction t = pluggyTransaction("t1", -1.0, "2026-03-10T10:00:00.000Z", "Food", TransactionType.DEBIT);
        when(body.getResults()).thenReturn(List.of(t));
        stubV2(id, Response.success(body));

        assertEquals(Map.of(id, List.of(t)), webhookService.fetchTransactions(List.of(id)));
    }

    @Test
    @DisplayName("fetchTransactions - Erro da Pluggy v2 vira ExternalServiceException")
    void fetchTransactions_pluggyError_throwsExternal() throws IOException {
        String id = UUID.randomUUID().toString();
        stubV2(id, Response.error(503, ResponseBody.create(null, "down")));

        assertThrows(ExternalServiceException.class, () -> webhookService.fetchTransactions(List.of(id)));
    }

    @Test
    @DisplayName("fetchTransactions - Id de conta fora do formato UUID vira ExternalServiceException")
    void fetchTransactions_invalidUuid_throwsExternal() {
        assertThrows(ExternalServiceException.class, () -> webhookService.fetchTransactions(List.of("nao-e-uuid")));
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
        assertEquals("acc-pluggy-1", result.get(0).getPluggyAcountId());
        assertSame(item, result.get(0).getItem());
    }

    @Test
    @DisplayName("saveAccounts - Atualiza o saldo de conta existente")
    void saveAccounts_existingAccount_updatesBalance() {
        Account accResponse = mock(Account.class);
        when(accResponse.getId()).thenReturn("acc-pluggy-1");
        when(accResponse.getBalance()).thenReturn(500.0);
        AccountEntity existingAcc = new AccountEntity();
        existingAcc.setPluggyAcountId("acc-pluggy-1");
        when(accountRepository.findByIds(List.of("acc-pluggy-1"))).thenReturn(List.of(existingAcc));
        when(accountRepository.saveAll(anyList())).thenAnswer(i -> i.getArguments()[0]);

        webhookService.saveAccounts(List.of(accResponse), new Item());

        assertEquals(0, existingAcc.getBalance().compareTo(new BigDecimal("500")));
    }

    @Test
    @DisplayName("saveAccounts - Lista vazia nao toca o banco")
    void saveAccounts_empty_doesNothing() {
        assertTrue(webhookService.saveAccounts(List.of(), new Item()).isEmpty());
        verifyNoInteractions(accountRepository);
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
        acc.setPluggyAcountId(UUID.randomUUID().toString());
        return acc;
    }

    @SuppressWarnings("unchecked")
    private List<Transactions> capturedSaveAll() {
        ArgumentCaptor<List<Transactions>> captor = ArgumentCaptor.forClass(List.class);
        verify(transactionsRepository).saveAll(captor.capture());
        return captor.getValue();
    }

    @Test
    @DisplayName("saveNewTransactions - Salva so as novas, deduplica no payload e ignora sem data/valor/id")
    void saveNewTransactions_mixed_savesOnlyNewDistinctValid() {
        AccountEntity account = accountWithPluggyId();
        when(transactionsRepository.findByAccount(List.of(account))).thenReturn(Set.of("old"));
        Map<String, List<Transaction>> fetched = Map.of(account.getPluggyAcountId(), List.of(
                pluggyTransaction("old", -1.0, "2026-03-10T10:00:00.000Z", "Food", TransactionType.DEBIT),
                pluggyTransaction("new", 10.0, "2026-03-11T10:00:00.000Z", null, TransactionType.CREDIT),
                pluggyTransaction("new", 10.0, "2026-03-11T10:00:00.000Z", null, TransactionType.CREDIT),
                pluggyTransaction("nodate", 10.0, null, null, TransactionType.CREDIT),
                pluggyTransaction(null, 10.0, "2026-03-11T10:00:00.000Z", null, TransactionType.CREDIT)));

        webhookService.saveNewTransactions(fetched, List.of(account));

        List<Transactions> saved = capturedSaveAll();
        assertEquals(1, saved.size());
        Transactions t = saved.get(0);
        assertEquals("new", t.getPluggyTransactionsId());
        assertEquals("Others", t.getCategory());
        assertEquals("CREDIT", t.getType());
        assertEquals("03/2026", t.getMonthYear());
        assertSame(account, t.getAccount());
    }

    @Test
    @DisplayName("saveNewTransactions - Sem contas nao consulta nem grava")
    void saveNewTransactions_noAccounts_doesNothing() {
        webhookService.saveNewTransactions(Map.of(), List.of());

        verifyNoInteractions(transactionsRepository);
    }

    @Test
    @DisplayName("saveNewTransactions - Nada novo nao chama saveAll")
    void saveNewTransactions_nothingNew_doesNotSave() {
        AccountEntity account = accountWithPluggyId();
        when(transactionsRepository.findByAccount(List.of(account))).thenReturn(Set.of());

        webhookService.saveNewTransactions(Map.of(account.getPluggyAcountId(), List.of()), List.of(account));

        verify(transactionsRepository, never()).saveAll(any());
    }
}
