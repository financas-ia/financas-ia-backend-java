package com.example.financas.pluggy.service;

import ai.pluggy.client.PluggyApiService;
import ai.pluggy.client.PluggyClient;
import ai.pluggy.client.response.*;
import com.example.financas.shared.exception.dto.BadRequestException;
import com.example.financas.pluggy.domain.PluggyCustomV2Api;
import com.example.financas.pluggy.domain.dto.SaveItemDTO;
import com.example.financas.pluggy.domain.entity.Transactions;
import org.mockito.ArgumentCaptor;
import java.math.BigDecimal;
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
    private TransactionsRepository transactionsRepository;

    @Mock
    private AccountRepository accountRepository;

    @Mock
    private ItemRepository itemRepository;

    @Mock
    private UserRepository userRepository;

    @InjectMocks
    private WebhookService webhookService;

    @BeforeEach
    void setUp() {
        lenient().when(pluggyClient.service()).thenReturn(apiServiceMock);
    }

    @Test
    @DisplayName("saveItem - Deve buscar item na Pluggy, vincular ao usuario e salvar")
    void saveItem_Success() throws IOException {
        String itemId = "item-123";
        UUID userId = UUID.randomUUID();

        SaveItemDTO dto = new SaveItemDTO(itemId);

        ItemResponse itemResponse = mock(ItemResponse.class);
        Connector connector = mock(Connector.class);
        User userMock = new User();
        userMock.setId(userId);

        when(itemResponse.getClientUserId()).thenReturn(userId.toString());
        when(itemResponse.getStatus()).thenReturn(ItemStatus.UPDATED);
        when(itemResponse.getConnector()).thenReturn(connector);
        when(connector.getName()).thenReturn("Banco Itaú");
        when(connector.getImageUrl()).thenReturn("http://image.png");

        Call<ItemResponse> callMock = mock(Call.class);
        when(apiServiceMock.getItem(itemId)).thenReturn(callMock);
        when(callMock.execute()).thenReturn(Response.success(itemResponse));

        when(userRepository.findById(userId)).thenReturn(Optional.of(userMock));
        when(itemRepository.save(any(Item.class))).thenAnswer(i -> i.getArguments()[0]);

        Item result = webhookService.saveItem(dto, userMock);

        assertNotNull(result);
        assertEquals(itemId, result.getPluggyItemId());
        assertEquals("Banco Itaú", result.getInstitutionName());
        assertEquals(userMock, result.getUser());
        verify(itemRepository, times(1)).save(any(Item.class));
    }

    @Test
    @DisplayName("saveItem - Deve recusar item de outro usuario")
    void saveItem_OtherUser_ThrowsForbidden() throws IOException {
        ItemResponse itemResponse = mock(ItemResponse.class);
        when(itemResponse.getClientUserId()).thenReturn(UUID.randomUUID().toString());

        Call<ItemResponse> callMock = mock(Call.class);
        when(apiServiceMock.getItem("item-123")).thenReturn(callMock);
        when(callMock.execute()).thenReturn(Response.success(itemResponse));

        User other = new User();
        other.setId(UUID.randomUUID());

        assertThrows(com.example.financas.shared.exception.ForbiddenException.class,
                () -> webhookService.saveItem(new SaveItemDTO("item-123"), other));
        verify(itemRepository, never()).save(any());
    }

    @Test
    @DisplayName("saveItem - Deve lancar excecao quando a chamada da Pluggy falhar")
    void saveItem_PluggyError_ThrowsException() throws IOException {
        SaveItemDTO dto = new SaveItemDTO("item-123");

        Call<ItemResponse> callMock = mock(Call.class);
        when(apiServiceMock.getItem("item-123")).thenReturn(callMock);
        when(callMock.execute()).thenReturn(Response.error(400, ResponseBody.create(null, "Error")));

        assertThrows(RuntimeException.class, () -> webhookService.saveItem(dto, new User()));
        verify(itemRepository, never()).save(any());
    }

    @Test
    @DisplayName("saveAccount - Deve buscar contas na Pluggy e salvar todas")
    void saveAccount_Success() throws IOException {
        String itemId = "item-123";
        Item item = new Item();

        // 1. Mock do objeto Account unitário
        Account accResponse = mock(Account.class);
        when(accResponse.getBalance()).thenReturn(150.0);
        when(accResponse.getNumber()).thenReturn("12345");
        when(accResponse.getCurrencyCode()).thenReturn("BRL");
        when(accResponse.getName()).thenReturn("Conta Corrente");
        when(accResponse.getId()).thenReturn("acc-pluggy-1");

        // 2. Mock do AccountsResponse (resposta correta da SDK da Pluggy para contas)
        AccountsResponse accountsResponseMock = mock(AccountsResponse.class);
        when(accountsResponseMock.getResults()).thenReturn(List.of(accResponse));

        Call<AccountsResponse> callMock = mock(Call.class);
        when(apiServiceMock.getAccounts(itemId)).thenReturn(callMock);
        when(callMock.execute()).thenReturn(Response.success(accountsResponseMock));

        when(accountRepository.saveAll(anyList())).thenAnswer(i -> i.getArguments()[0]);

        List<AccountEntity> result = webhookService.saveAccount(itemId, item);

        assertNotNull(result);
        assertEquals(1, result.size());
        assertEquals("acc-pluggy-1", result.get(0).getPluggyAcountId());
        verify(accountRepository, times(1)).saveAll(anyList());
    }

    @Test
    @DisplayName("updateAccount - Deve atualizar saldo de conta existente")
    void updateAccount_Success() throws IOException {
        String itemId = "item-123";
        Item item = new Item();

        Account accResponse = mock(Account.class);
        when(accResponse.getId()).thenReturn("acc-pluggy-1");
        when(accResponse.getBalance()).thenReturn(500.0);

        AccountsResponse accountsResponseMock = mock(AccountsResponse.class);
        when(accountsResponseMock.getResults()).thenReturn(List.of(accResponse));

        Call<AccountsResponse> callMock = mock(Call.class);
        when(apiServiceMock.getAccounts(itemId)).thenReturn(callMock);
        when(callMock.execute()).thenReturn(Response.success(accountsResponseMock));

        // Simula que a conta JA EXISTE no banco local
        AccountEntity existingAcc = new AccountEntity();
        existingAcc.setPluggyAcountId("acc-pluggy-1");

        when(accountRepository.findByIds(List.of("acc-pluggy-1"))).thenReturn(List.of(existingAcc));

        webhookService.updateAccount(itemId, item);

        // Garante que o saldo foi atualizado para 500.0
        assertEquals(0, existingAcc.getBalance().compareTo(new java.math.BigDecimal("500")));
        verify(accountRepository, times(1)).saveAll(anyList());
    }

    private PluggyCustomV2Api v2Api;

    private WebhookService spyWithV2(List<Transaction> results) throws IOException {
        v2Api = mock(PluggyCustomV2Api.class);
        TransactionsResponse body = mock(TransactionsResponse.class);
        when(body.getResults()).thenReturn(results);
        Call<TransactionsResponse> call = mock(Call.class);
        when(call.execute()).thenReturn(Response.success(body));
        when(v2Api.getTransactionsV2(any(UUID.class))).thenReturn(call);
        WebhookService spy = spy(webhookService);
        doReturn(v2Api).when(spy).buildV2Api();
        return spy;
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
    @DisplayName("saveTransactions - Deve salvar transacao com data, categoria padrao, tipo e mes da transacao")
    void saveTransactions_newTransaction_savesCompleteEntity() throws IOException {
        WebhookService spy = spyWithV2(List.of(
                pluggyTransaction("t1", -50.0, "2026-03-31T23:30:00.000-03:00", null, TransactionType.DEBIT)));
        AccountEntity account = accountWithPluggyId();

        spy.saveTransactions("item-1", new Item(), List.of(account));

        List<Transactions> saved = capturedSaveAll();
        assertEquals(1, saved.size());
        Transactions t = saved.get(0);
        assertNotNull(t.getDate());
        assertEquals("Others", t.getCategory());
        assertEquals("DEBIT", t.getType());
        assertEquals("03/2026", t.getMonthYear());
        assertEquals(account, t.getAccount());
        assertEquals(0, new BigDecimal("-50.0").compareTo(t.getAmount()));
    }

    @Test
    @DisplayName("saveTransactions - Transacao de marco processada em abril mantem monthYear de marco (fuso Sao Paulo)")
    void saveTransactions_dateAtMonthBoundary_usesSaoPauloMonth() throws IOException {
        // 2026-04-01T02:00Z equivale a 31/03 23:00 em Sao Paulo
        WebhookService spy = spyWithV2(List.of(
                pluggyTransaction("t1", -1.0, "2026-04-01T02:00:00.000Z", "Food", TransactionType.DEBIT)));

        spy.saveTransactions("item-1", new Item(), List.of(accountWithPluggyId()));

        assertEquals("03/2026", capturedSaveAll().get(0).getMonthYear());
    }

    @Test
    @DisplayName("saveTransactions - Transacao antiga importada hoje usa o mes da propria data, nao o da importacao")
    void saveTransactions_oldTransaction_usesTransactionMonthNotImportMonth() throws IOException {
        WebhookService spy = spyWithV2(List.of(
                pluggyTransaction("t1", -1.0, "2025-03-15T12:00:00.000Z", "Food", TransactionType.DEBIT)));

        spy.saveTransactions("item-1", new Item(), List.of(accountWithPluggyId()));

        assertEquals("03/2025", capturedSaveAll().get(0).getMonthYear());
    }

    @Test
    @DisplayName("saveTransactions - Meia-noite em Sao Paulo (03:00Z) ja pertence ao mes seguinte")
    void saveTransactions_midnightSaoPaulo_usesNextMonth() throws IOException {
        WebhookService spy = spyWithV2(List.of(
                pluggyTransaction("t1", -1.0, "2026-04-01T03:00:00.000Z", "Food", TransactionType.DEBIT)));

        spy.saveTransactions("item-1", new Item(), List.of(accountWithPluggyId()));

        assertEquals("04/2026", capturedSaveAll().get(0).getMonthYear());
    }

    @Test
    @DisplayName("saveTransactions - Deve deduplicar transacoes com o mesmo id no mesmo payload")
    void saveTransactions_duplicatedIdInPayload_savesOnce() throws IOException {
        WebhookService spy = spyWithV2(List.of(
                pluggyTransaction("t1", -1.0, "2026-03-10T10:00:00.000Z", "Food", TransactionType.DEBIT),
                pluggyTransaction("t1", -1.0, "2026-03-10T10:00:00.000Z", "Food", TransactionType.DEBIT)));

        spy.saveTransactions("item-1", new Item(), List.of(accountWithPluggyId()));

        assertEquals(1, capturedSaveAll().size());
    }

    @Test
    @DisplayName("saveTransactions - Deve lancar BadRequestException quando a Pluggy v2 responde erro")
    void saveTransactions_pluggyError_throwsBadRequest() throws IOException {
        v2Api = mock(PluggyCustomV2Api.class);
        Call<TransactionsResponse> call = mock(Call.class);
        when(call.execute()).thenReturn(Response.error(500, ResponseBody.create(null, "boom")));
        when(v2Api.getTransactionsV2(any(UUID.class))).thenReturn(call);
        WebhookService spy = spy(webhookService);
        doReturn(v2Api).when(spy).buildV2Api();

        assertThrows(BadRequestException.class,
                () -> spy.saveTransactions("item-1", new Item(), List.of(accountWithPluggyId())));
        verify(transactionsRepository, never()).saveAll(any());
    }

    @Test
    @DisplayName("updateTransicional - Deve salvar somente transacoes novas, com os mesmos valores do caminho de importacao")
    void updateTransicional_newAndExistingTransactions_savesOnlyNew() throws IOException {
        WebhookService spy = spyWithV2(List.of(
                pluggyTransaction("old", -1.0, "2026-03-10T10:00:00.000Z", "Food", TransactionType.DEBIT),
                pluggyTransaction("new", 10.0, "2026-03-11T10:00:00.000Z", null, TransactionType.CREDIT),
                pluggyTransaction("new", 10.0, "2026-03-11T10:00:00.000Z", null, TransactionType.CREDIT)));
        Item item = new Item();
        AccountEntity account = accountWithPluggyId();
        when(accountRepository.findByItem(item)).thenReturn(List.of(account));
        when(transactionsRepository.findByAccount(List.of(account))).thenReturn(Set.of("old"));

        spy.updateTransicional("item-1", item);

        List<Transactions> saved = capturedSaveAll();
        assertEquals(1, saved.size());
        Transactions t = saved.get(0);
        assertEquals("new", t.getPluggyTransactionsId());
        assertNotNull(t.getDate());
        assertEquals("Others", t.getCategory());
        assertEquals("CREDIT", t.getType());
        assertEquals("03/2026", t.getMonthYear());
    }

    @Test
    @DisplayName("updateTransicional - Sem contas, nao consulta o repositorio de transacoes nem a Pluggy")
    void updateTransicional_noAccounts_doesNotCallRepositoryOrPluggy() throws IOException {
        Item item = new Item();
        when(accountRepository.findByItem(item)).thenReturn(List.of());

        webhookService.updateTransicional("item-1", item);

        verify(transactionsRepository, never()).findByAccount(any());
        verify(transactionsRepository, never()).saveAll(any());
        verify(pluggyClient, never()).getHttpClient();
    }

    @Test
    @DisplayName("updateTransicional - Deve lancar BadRequestException quando a Pluggy v2 responde erro")
    void updateTransicional_pluggyError_throwsBadRequest() throws IOException {
        v2Api = mock(PluggyCustomV2Api.class);
        Call<TransactionsResponse> call = mock(Call.class);
        when(call.execute()).thenReturn(Response.error(503, ResponseBody.create(null, "down")));
        when(v2Api.getTransactionsV2(any(UUID.class))).thenReturn(call);
        WebhookService spy = spy(webhookService);
        doReturn(v2Api).when(spy).buildV2Api();
        Item item = new Item();
        when(accountRepository.findByItem(item)).thenReturn(List.of(accountWithPluggyId()));
        when(transactionsRepository.findByAccount(anyList())).thenReturn(Set.of());

        assertThrows(BadRequestException.class, () -> spy.updateTransicional("item-1", item));
    }

    @Test
    @DisplayName("updateAccount - Erro 5xx da Pluggy deve lancar BadRequestException (sem NPE)")
    void updateAccount_pluggyError_throwsBadRequest() throws IOException {
        Call<AccountsResponse> callMock = mock(Call.class);
        when(apiServiceMock.getAccounts("item-123")).thenReturn(callMock);
        when(callMock.execute()).thenReturn(Response.error(500, ResponseBody.create(null, "fail")));

        assertThrows(BadRequestException.class, () -> webhookService.updateAccount("item-123", new Item()));
        verify(accountRepository, never()).saveAll(anyList());
    }

    @Test
    @DisplayName("updateAccount - Corpo sem resultados (null) deve lancar BadRequestException")
    void updateAccount_nullResults_throwsBadRequest() throws IOException {
        AccountsResponse empty = mock(AccountsResponse.class);
        when(empty.getResults()).thenReturn(null);
        Call<AccountsResponse> callMock = mock(Call.class);
        when(apiServiceMock.getAccounts("item-123")).thenReturn(callMock);
        when(callMock.execute()).thenReturn(Response.success(empty));

        assertThrows(BadRequestException.class, () -> webhookService.updateAccount("item-123", new Item()));
    }
}
