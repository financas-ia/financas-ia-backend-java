package com.example.financas.pluggy.service;

import ai.pluggy.client.PluggyClient;
import ai.pluggy.client.response.Account;
import ai.pluggy.client.response.ItemResponse;
import ai.pluggy.client.response.Transaction;
import com.example.financas.pluggy.domain.dto.SaveItemDTO;
import com.example.financas.pluggy.domain.entity.AccountEntity;
import com.example.financas.pluggy.domain.entity.Item;
import com.example.financas.pluggy.domain.entity.Transactions;
import com.example.financas.pluggy.repository.AccountRepository;
import com.example.financas.pluggy.repository.ItemRepository;
import com.example.financas.pluggy.repository.TransactionsRepository;
import com.example.financas.shared.exception.ExternalServiceException;
import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.shared.exception.dto.BadRequestException;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;

/**
 * Metodos {@code fetch*} fazem HTTP na Pluggy e nao abrem transacao (o chamador nao deve estar dentro de uma).
 * Metodos {@code save*}/{@code update*} so persistem e sao chamados numa transacao curta, depois das buscas.
 */
@Service
public class WebhookService {

    private static final Logger log = LoggerFactory.getLogger(WebhookService.class);

    private final PluggyClient pluggyClient;
    private final PluggyApiFactory pluggyApiFactory;
    private final PluggyTransactionMapper transactionMapper;
    private final TransactionsRepository transactionsRepository;
    private final AccountRepository accountRepository;
    private final ItemRepository itemRepository;
    private final UserRepository userRepository;

    public WebhookService(PluggyClient pluggyClient, PluggyApiFactory pluggyApiFactory,
                          PluggyTransactionMapper transactionMapper, TransactionsRepository transactionsRepository,
                          AccountRepository accountRepository, ItemRepository itemRepository,
                          UserRepository userRepository) {
        this.pluggyClient = pluggyClient;
        this.pluggyApiFactory = pluggyApiFactory;
        this.transactionMapper = transactionMapper;
        this.transactionsRepository = transactionsRepository;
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

    /** Transacoes v2 de cada conta, indexadas pelo id da conta na Pluggy. Falha em qualquer conta aborta tudo. */
    public Map<String, List<Transaction>> fetchTransactions(Collection<String> pluggyAccountIds) {
        Map<String, List<Transaction>> result = new LinkedHashMap<>();
        for (String accountId : pluggyAccountIds) {
            UUID accountUuid;
            try {
                accountUuid = UUID.fromString(accountId);
            } catch (IllegalArgumentException e) {
                log.warn("Pluggy: id de conta fora do formato UUID");
                throw new ExternalServiceException(PluggyCalls.UNAVAILABLE_MESSAGE, e);
            }
            var response = PluggyCalls.execute(
                    pluggyApiFactory.v2Api().getTransactionsV2(accountUuid), "getTransactionsV2");
            result.put(accountId, response.getResults() == null ? List.of() : response.getResults());
        }
        return result;
    }

    // ---- Persistencia (transacao curta, sem HTTP) ----

    @Transactional(rollbackFor = Exception.class)
    public Item saveItem(ItemResponse item, User authenticatedUser) {
        User user = this.userRepository.findById(authenticatedUser.getId())
                .orElseThrow(() -> new NotFoundException("Not found User"));

        Item saveItem = new Item();
        saveItem.setPluggyItemId(item.getId());
        saveItem.setStatus(item.getStatus().getValue());
        saveItem.setInstitutionName(item.getConnector().getName());
        saveItem.setInstitutionImageUrl(item.getConnector().getImageUrl());
        saveItem.setUser(user);
        return this.itemRepository.save(saveItem);
    }

    /** Cria as contas novas e atualiza o saldo das existentes; devolve todas. */
    @Transactional(rollbackFor = Exception.class)
    public List<AccountEntity> saveAccounts(List<Account> accounts, Item item) {
        if (accounts.isEmpty()) {
            return List.of();
        }
        List<String> pluggyIds = accounts.stream().map(Account::getId).toList();
        List<AccountEntity> existing = accountRepository.findByIds(pluggyIds);

        List<AccountEntity> toSave = accounts.stream().map(account -> {
            Optional<AccountEntity> found = existing.stream()
                    .filter(c -> c.getPluggyAcountId().equals(account.getId()))
                    .findFirst();
            if (found.isPresent()) {
                AccountEntity exists = found.get();
                exists.setBalance(BigDecimal.valueOf(account.getBalance()));
                return exists;
            }
            AccountEntity newAcc = new AccountEntity();
            newAcc.setSubtype(account.getSubtype());
            newAcc.setType(account.getType());
            newAcc.setItem(item);
            newAcc.setName(account.getName());
            newAcc.setNumber(account.getNumber());
            newAcc.setBalance(BigDecimal.valueOf(account.getBalance()));
            newAcc.setPluggyAcountId(account.getId());
            newAcc.setCurrencyCode(account.getCurrencyCode());
            return newAcc;
        }).toList();

        return this.accountRepository.saveAll(toSave);
    }

    /** Grava so as transacoes ainda desconhecidas (por id da Pluggy), deduplicando tambem dentro do payload. */
    @Transactional(rollbackFor = Exception.class)
    public void saveNewTransactions(Map<String, List<Transaction>> byPluggyAccountId, List<AccountEntity> accounts) {
        if (accounts.isEmpty()) {
            return;
        }
        Set<String> known = new HashSet<>(this.transactionsRepository.findByAccount(accounts));
        List<Transactions> toSave = new ArrayList<>();
        for (AccountEntity account : accounts) {
            List<Transaction> fetched = byPluggyAccountId.get(account.getPluggyAcountId());
            if (fetched != null) {
                toSave.addAll(toNewTransactions(fetched, account, known));
            }
        }
        if (!toSave.isEmpty()) {
            this.transactionsRepository.saveAll(toSave);
        }
    }

    private List<Transactions> toNewTransactions(List<Transaction> fetched, AccountEntity account, Set<String> knownIds) {
        List<Transactions> result = new ArrayList<>();
        for (var dto : fetched) {
            if (dto.getId() == null) {
                log.warn("Transacao ignorada: id ausente");
                continue;
            }
            if (knownIds.contains(dto.getId())) {
                continue;
            }
            Optional<Transactions> entity = transactionMapper.toEntity(dto, account);
            if (entity.isEmpty()) {
                continue;
            }
            knownIds.add(dto.getId());
            result.add(entity.get());
        }
        return result;
    }
}
