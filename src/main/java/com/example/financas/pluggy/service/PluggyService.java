package com.example.financas.pluggy.service;

import ai.pluggy.client.response.Account;
import ai.pluggy.client.response.ItemResponse;
import ai.pluggy.client.response.Transaction;
import ai.pluggy.client.response.WebhookEventPayload;
import ai.pluggy.client.response.WebhookEventType;
import com.example.financas.config.db.SystemContext;
import com.example.financas.config.db.UserContext;
import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.pluggy.domain.dto.SaveItemDTO;
import com.example.financas.pluggy.domain.entity.AccountEntity;
import com.example.financas.pluggy.domain.entity.Item;
import com.example.financas.pluggy.repository.AccountRepository;
import com.example.financas.pluggy.repository.ItemRepository;
import com.example.financas.user.domain.entity.User;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class PluggyService {

    private final ItemRepository itemRepository;
    private final AccountRepository accountRepository;
    private final WebhookService webhookService;
    private final TransactionTemplate transactionTemplate;

    public PluggyService(ItemRepository itemRepository, AccountRepository accountRepository, WebhookService webhookService,
                         PlatformTransactionManager transactionManager) {
        this.itemRepository = itemRepository;
        this.accountRepository = accountRepository;
        this.webhookService = webhookService;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    /**
     * Sem transacao no metodo: as buscas HTTP na Pluggy rodam primeiro e a persistencia (item, contas e
     * transacoes) acontece numa unica transacao curta, de modo que nada parcial e gravado se a Pluggy falhar.
     */
    public void startAccount(SaveItemDTO data, User user) {
        ItemResponse itemResponse = webhookService.fetchItem(data, user);
        List<Account> accounts = webhookService.fetchAccounts(data.itemId());
        Map<String, List<Transaction>> transactions = webhookService.fetchTransactions(
                accounts.stream().map(Account::getId).toList());

        transactionTemplate.executeWithoutResult(status -> {
            Item item = webhookService.saveItem(itemResponse, user);
            List<AccountEntity> saved = webhookService.saveAccounts(accounts, item);
            webhookService.saveNewTransactions(transactions, saved);
        });
    }

    /**
     * Webhook publico (sem usuario logado), em dois passos (ADR-010): o passo 1 descobre o dono do item em contexto
     * de sistema (so o SELECT); o passo 2 processa tudo como esse usuario, de modo que o RLS barre qualquer
     * escrita em dados de outro usuario. As transacoes abrem dentro dos blocos.
     */
    public void update(WebhookEventPayload payload) {
        String pluggyItemId = payload.getItemId();

        UUID ownerId = SystemContext.run("pluggy:webhook-lookup",
                () -> itemRepository.findByPluggyItemId(pluggyItemId).map(i -> i.getUser().getId()))
                .orElseThrow(() -> new NotFoundException("Not Found Item"));

        UserContext.runAs(ownerId, () -> {
            if (WebhookEventType.ITEM_UPDATED.equals(payload.getEvent())) {
                syncItem(pluggyItemId);
            } else if (WebhookEventType.ITEM_ERROR.equals(payload.getEvent())) {
                transactionTemplate.executeWithoutResult(status -> {
                    Item item = findItem(pluggyItemId);
                    item.setStatus("ERROR");
                    itemRepository.save(item);
                });
            }
        });
    }

    /** HTTP primeiro (fora de transacao); depois contas, transacoes e status do item numa transacao so. */
    private void syncItem(String pluggyItemId) {
        List<Account> accounts = webhookService.fetchAccounts(pluggyItemId);
        Map<String, List<Transaction>> transactions = webhookService.fetchTransactions(
                accounts.stream().map(Account::getId).toList());

        transactionTemplate.executeWithoutResult(status -> {
            Item item = findItem(pluggyItemId);
            List<AccountEntity> saved = webhookService.saveAccounts(accounts, item);
            webhookService.saveNewTransactions(transactions, saved);
            item.setStatus("UPDATED");
            itemRepository.save(item);
        });
    }

    private Item findItem(String pluggyItemId) {
        return itemRepository.findByPluggyItemId(pluggyItemId)
                .orElseThrow(() -> new NotFoundException("Not Found Item"));
    }
}
