package com.example.financas.pluggy.service;

import ai.pluggy.client.PluggyClient;
import ai.pluggy.client.response.Account;
import ai.pluggy.client.response.ItemResponse;
import ai.pluggy.client.response.Transaction;
import com.example.financas.pluggy.domain.PluggyCustomV2Api;
import com.example.financas.pluggy.domain.dto.SaveItemDTO;
import com.example.financas.pluggy.domain.entity.AccountEntity;
import com.example.financas.pluggy.domain.entity.Item;
import com.example.financas.pluggy.domain.entity.ItemStatus;
import com.example.financas.pluggy.domain.entity.Transactions;
import com.example.financas.pluggy.repository.AccountRepository;
import com.example.financas.pluggy.repository.ItemRepository;
import com.example.financas.shared.exception.ConflictException;
import com.example.financas.shared.exception.ExternalServiceException;
import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.shared.exception.dto.BadRequestException;
import com.example.financas.shared.money.MoneyUtil;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

/**
 * Metodos {@code fetch*} fazem HTTP na Pluggy e nao abrem transacao (o chamador nao deve estar dentro de uma).
 * Metodos {@code save*}/{@code update*} so persistem e sao chamados numa transacao curta, depois das buscas.
 */
@Service
public class WebhookService {

    private static final Logger log = LoggerFactory.getLogger(WebhookService.class);

    /** Trava contra loop infinito se a Pluggy devolver paginacao inconsistente. */
    static final int MAX_PAGES = 200;

    private final PluggyClient pluggyClient;
    private final PluggyApiFactory pluggyApiFactory;
    private final PluggyTransactionMapper transactionMapper;
    private final PluggyTransactionStore transactionStore;
    private final AccountRepository accountRepository;
    private final ItemRepository itemRepository;
    private final UserRepository userRepository;

    /** Retry de 429/5xx nas paginas de transacoes (ajustavel nos testes). */
    int retryMaxAttempts = 3;
    long retryBackoffMillis = 500;

    public WebhookService(PluggyClient pluggyClient, PluggyApiFactory pluggyApiFactory,
                          PluggyTransactionMapper transactionMapper, PluggyTransactionStore transactionStore,
                          AccountRepository accountRepository, ItemRepository itemRepository,
                          UserRepository userRepository) {
        this.pluggyClient = pluggyClient;
        this.pluggyApiFactory = pluggyApiFactory;
        this.transactionMapper = transactionMapper;
        this.transactionStore = transactionStore;
        this.accountRepository = accountRepository;
        this.itemRepository = itemRepository;
        this.userRepository = userRepository;
    }

    // ---- HTTP (sem transacao) ----

    /** Busca o item na Pluggy e confere que pertence ao usuario autenticado. 404 se a Pluggy nao o conhece. */
    public ItemResponse fetchItem(SaveItemDTO data, User authenticatedUser) {
        ItemResponse item = PluggyCalls.execute(pluggyClient.service().getItem(data.itemId()),
                "getItem", "Item nao encontrado");
        String userId = item.getClientUserId();
        if (userId == null) {
            throw new BadRequestException("UserId is Null");
        }
        if (!userId.equals(authenticatedUser.getId().toString())) {
            throw new NotFoundException("Item nao encontrado");
        }
        return item;
    }

    public List<Account> fetchAccounts(String itemId) {
        var response = PluggyCalls.execute(pluggyClient.service().getAccounts(itemId), "getAccounts");
        if (response.getResults() == null) {
            throw new ExternalServiceException(PluggyCalls.UNAVAILABLE_MESSAGE);
        }
        return response.getResults();
    }

    /**
     * Transacoes v2 de cada conta, indexadas pelo id da conta na Pluggy, percorrendo todas as paginas. {@code from}
     * (opcional) limita a data inicial para a sincronizacao incremental. Falha em qualquer pagina aborta tudo.
     */
    public Map<String, List<Transaction>> fetchTransactions(Collection<String> pluggyAccountIds, LocalDate from) {
        String fromParam = from == null ? null : from.toString();
        Map<String, List<Transaction>> result = new LinkedHashMap<>();
        for (String accountId : pluggyAccountIds) {
            UUID accountUuid;
            try {
                accountUuid = UUID.fromString(accountId);
            } catch (IllegalArgumentException e) {
                log.warn("Pluggy: id de conta fora do formato UUID");
                throw new ExternalServiceException(PluggyCalls.UNAVAILABLE_MESSAGE, e);
            }
            result.put(accountId, fetchAllPages(accountUuid, fromParam));
        }
        return result;
    }

    /** Segue o {@code next} de cada pagina ate vir nulo. Resposta fora do contrato aborta: nunca devolve lista parcial. */
    private List<Transaction> fetchAllPages(UUID accountUuid, String dateFrom) {
        List<Transaction> all = new ArrayList<>();
        Set<String> followed = new HashSet<>();
        String next = null;
        do {
            final String current = next;
            var response = PluggyCalls.executeWithRetry(
                    () -> current == null
                            ? pluggyApiFactory.v2Api().getTransactions(accountUuid, dateFrom)
                            : pluggyApiFactory.v2Api().getNextTransactions(PluggyCustomV2Api.TRANSACTIONS_PATH + current),
                    "getTransactionsV2", retryMaxAttempts, retryBackoffMillis);
            if (response.getResults() == null) {
                throw invalidPagination("pagina sem results");
            }
            all.addAll(response.getResults());
            next = response.getNext();
            if (next != null) {
                if (!next.startsWith("?")) {
                    throw invalidPagination("next fora do formato");
                }
                if (!followed.add(next)) {
                    throw invalidPagination("next repetido");
                }
                if (followed.size() >= MAX_PAGES) {
                    throw invalidPagination("mais de " + MAX_PAGES + " paginas");
                }
            }
        } while (next != null);
        return all;
    }

    private static ExternalServiceException invalidPagination(String reason) {
        log.warn("Pluggy: paginacao de transacoes interrompida: {}", reason);
        return new ExternalServiceException(PluggyCalls.UNAVAILABLE_MESSAGE);
    }

    // ---- Persistencia (transacao curta, sem HTTP) ----

    /**
     * Find-or-create do item por {@code pluggyItemId}: repetir o save-item reaproveita o item do mesmo usuario
     * (atualizando status e instituicao). Item de outro usuario nao e visivel pelo RLS: a insercao viola o unique e
     * o chamador converte em 409 (ver {@link #resolveItemAfterConflict}).
     */
    @Transactional(rollbackFor = Exception.class)
    public Item saveItem(ItemResponse item, User authenticatedUser) {
        User user = this.userRepository.findById(authenticatedUser.getId())
                .orElseThrow(() -> new NotFoundException("Not found User"));

        Item entity = this.itemRepository.findByPluggyItemId(item.getId()).orElseGet(Item::new);
        if (entity.getId() != null && !entity.getUser().getId().equals(user.getId())) {
            throw new ConflictException("Item ja vinculado a outra conta");
        }
        entity.setPluggyItemId(item.getId());
        entity.setStatus(ItemStatus.fromPluggy(item.getStatus() == null ? null : item.getStatus().getValue()));
        entity.setDisconnectPendingAt(null);
        entity.setDisconnectAttempts(0);
        entity.setInstitutionName(item.getConnector().getName());
        entity.setInstitutionImageUrl(item.getConnector().getImageUrl());
        entity.setSandbox(Boolean.TRUE.equals(item.getConnector().getIsSandbox()));
        entity.setUser(user);
        entity.setDisconnectedAt(null);
        return this.itemRepository.saveAndFlush(entity);
    }

    /** Apos violacao do unique em {@link #saveItem}: o item e do mesmo usuario (corrida) ou de outro (409). */
    @Transactional(readOnly = true)
    public void resolveItemAfterConflict(String pluggyItemId) {
        if (itemRepository.findByPluggyItemId(pluggyItemId).isEmpty()) {
            throw new ConflictException("Item ja vinculado a outra conta");
        }
    }

    /**
     * Upsert das contas do item (por id da Pluggy): cria as novas, atualiza saldo e reativa as existentes e marca
     * {@code active = false} nas contas do item que sumiram da Pluggy (as transacoes sao mantidas). Lista vazia e
     * tratada como resposta suspeita: so loga aviso e nao inativa nada. Apenas contas BRL sao persistidas (moeda
     * nula, em branco ou outra e ignorada com log WARN sem dados da conta); conta existente que passa a vir em outra
     * moeda e inativada. Se so houver contas nao-BRL, so as presentes no payload sao inativadas (as demais nao sao
     * tocadas). Devolve as contas BRL presentes na Pluggy.
     */
    @Transactional(rollbackFor = Exception.class)
    public List<AccountEntity> saveAccounts(List<Account> accounts, Item item) {
        Map<String, AccountEntity> existing = new HashMap<>();
        if (!accounts.isEmpty()) {
            for (AccountEntity e : accountRepository.findByIds(accounts.stream().map(Account::getId).toList())) {
                existing.put(e.getPluggyAccountId(), e);
            }
        }

        Map<String, AccountEntity> toSave = new LinkedHashMap<>();
        List<Account> ignored = new ArrayList<>();
        for (Account account : accounts) {
            if (!MoneyUtil.isBrl(account.getCurrencyCode())) {
                ignored.add(account);
                continue;
            }
            AccountEntity entity = existing.get(account.getId());
            if (entity == null) {
                entity = new AccountEntity();
                entity.setPluggyAccountId(account.getId());
                entity.setItem(item);
            }
            entity.setSubtype(account.getSubtype());
            entity.setType(account.getType());
            entity.setName(account.getName());
            entity.setNumber(account.getNumber());
            entity.setBalance(MoneyUtil.fromDouble(account.getBalance()));
            entity.setCurrencyCode(MoneyUtil.BRL);
            entity.setActive(true);
            toSave.put(account.getId(), entity);
        }

        if (!ignored.isEmpty()) {
            log.warn("Pluggy: {} conta(s) ignorada(s) por moeda diferente de BRL (tipos={}, moedas={})",
                    ignored.size(),
                    ignored.stream().map(Account::getType).distinct().toList(),
                    ignored.stream().map(a -> a.getCurrencyCode() == null || a.getCurrencyCode().isBlank()
                            ? "(vazia)" : a.getCurrencyCode().trim()).distinct().toList());
        }

        List<AccountEntity> saved = toSave.isEmpty() ? List.of() : this.accountRepository.saveAll(new ArrayList<>(toSave.values()));

        if (accounts.isEmpty()) {
            log.warn("Pluggy: lista de contas vazia para o item; contas existentes mantidas sem alteracao");
        } else if (toSave.isEmpty()) {
            List<AccountEntity> deactivated = ignored.stream()
                    .map(a -> existing.get(a.getId()))
                    .filter(e -> e != null && e.isActive())
                    .peek(e -> e.setActive(false))
                    .toList();
            if (!deactivated.isEmpty()) {
                accountRepository.saveAll(deactivated);
            }
        } else if (item.getId() != null) {
            List<AccountEntity> vanished = accountRepository.findByItem(item).stream()
                    .filter(a -> a.isActive() && !toSave.containsKey(a.getPluggyAccountId()))
                    .peek(a -> a.setActive(false))
                    .toList();
            if (!vanished.isEmpty()) {
                accountRepository.saveAll(vanished);
            }
        }
        return saved;
    }

    /**
     * Upsert das transacoes (por conta e id da Pluggy) via {@link PluggyTransactionStore}: insere as novas e atualiza
     * as existentes (a categoria do usuario e preservada); repetir o mesmo payload nao duplica linhas.
     */
    @Transactional(rollbackFor = Exception.class)
    public void saveTransactions(Map<String, List<Transaction>> byPluggyAccountId, List<AccountEntity> accounts) {
        List<Transactions> incoming = new ArrayList<>();
        for (AccountEntity account : accounts) {
            List<Transaction> fetched = byPluggyAccountId.get(account.getPluggyAccountId());
            if (fetched == null) {
                continue;
            }
            for (var dto : fetched) {
                if (dto.getId() == null) {
                    log.warn("Transacao ignorada: id ausente");
                    continue;
                }
                transactionMapper.toEntity(dto, account).ifPresent(incoming::add);
            }
        }
        if (!incoming.isEmpty()) {
            transactionStore.upsert(incoming);
        }
    }
}
