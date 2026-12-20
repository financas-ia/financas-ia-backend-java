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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class PluggyService {

    private final ItemRepository itemRepository;
    private final AccountRepository accountRepository;
    private final WebhookService webhookService;
    private final Clock clock;
    private final TransactionTemplate transactionTemplate;

    /** Margem sobre a ultima sincronizacao: pega transacoes pendentes que mudaram de data. */
    static final int INCREMENTAL_MARGIN_DAYS = 30;
    private static final ZoneId SAO_PAULO = ZoneId.of("America/Sao_Paulo");

    public PluggyService(ItemRepository itemRepository, AccountRepository accountRepository, WebhookService webhookService,
                         Clock clock, PlatformTransactionManager transactionManager) {
        this.itemRepository = itemRepository;
        this.accountRepository = accountRepository;
        this.webhookService = webhookService;
        this.clock = clock;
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
                accounts.stream().map(Account::getId).toList(), null);

        try {
            persistStartAccount(itemResponse, user, accounts, transactions);
        } catch (DataIntegrityViolationException e) {
            if (!violatesItemUnique(e)) {
                throw e;
            }
            // Corrida (ou item de outro usuario, invisivel pelo RLS): o unique de pluggy_item_id barrou a insercao.
            // Se o item ja e do usuario, repete como atualizacao idempotente; senao resolveItemAfterConflict da 409.
            webhookService.resolveItemAfterConflict(itemResponse.getId());
            persistStartAccount(itemResponse, user, accounts, transactions);
        }
    }

    static final String ITEM_UNIQUE_CONSTRAINT = "uk_tb_items_pluggy_item_id";

    /** True so se a violacao for do unique de {@code pluggy_item_id} (nome da constraint na cadeia de causas). */
    static boolean violatesItemUnique(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof org.hibernate.exception.ConstraintViolationException cve
                    && ITEM_UNIQUE_CONSTRAINT.equalsIgnoreCase(cve.getConstraintName())) {
                return true;
            }
            if (t.getMessage() != null && t.getMessage().contains(ITEM_UNIQUE_CONSTRAINT)) {
                return true;
            }
        }
        return false;
    }

    private void persistStartAccount(ItemResponse itemResponse, User user, List<Account> accounts,
                                     Map<String, List<Transaction>> transactions) {
        transactionTemplate.executeWithoutResult(status -> {
            Item item = webhookService.saveItem(itemResponse, user);
            List<AccountEntity> saved = webhookService.saveAccounts(accounts, item);
            webhookService.saveTransactions(transactions, saved);
            item.setLastSyncedAt(Instant.now(clock));
            itemRepository.save(item);
        });
    }

    /**
     * Webhook publico (sem usuario logado), em dois passos (ADR-010): o passo 1 descobre o dono do item em contexto
     * de sistema (so o SELECT); o passo 2 processa tudo como esse usuario, de modo que o RLS barre qualquer
     * escrita em dados de outro usuario. As transacoes abrem dentro dos blocos.
     */
    public void update(WebhookEventPayload payload) {
        String pluggyItemId = payload.getItemId();

        record Owner(UUID id, boolean disconnected) {
        }
        Owner owner = SystemContext.run("pluggy:webhook-lookup",
                () -> itemRepository.findByPluggyItemId(pluggyItemId)
                        .map(i -> new Owner(i.getUser().getId(), i.getDisconnectedAt() != null)))
                .orElseThrow(() -> new NotFoundException("Not Found Item"));
        if (owner.disconnected()) {
            return; // item desconectado pelo usuario nao e mais sincronizado
        }
        UUID ownerId = owner.id();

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
    public void syncItem(String pluggyItemId) {
        LocalDate from = incrementalFrom(findItem(pluggyItemId));
        List<Account> accounts = webhookService.fetchAccounts(pluggyItemId);
        Map<String, List<Transaction>> transactions = webhookService.fetchTransactions(
                accounts.stream().map(Account::getId).toList(), from);

        transactionTemplate.executeWithoutResult(status -> {
            Item item = findItem(pluggyItemId);
            List<AccountEntity> saved = webhookService.saveAccounts(accounts, item);
            webhookService.saveTransactions(transactions, saved);
            item.setStatus("UPDATED");
            item.setLastSyncedAt(Instant.now(clock));
            itemRepository.save(item);
        });
    }

    /** Data inicial da sincronizacao incremental; nula (carga completa) se o item nunca sincronizou. */
    private LocalDate incrementalFrom(Item item) {
        if (item.getLastSyncedAt() == null) {
            return null;
        }
        return item.getLastSyncedAt().atZone(SAO_PAULO).toLocalDate().minusDays(INCREMENTAL_MARGIN_DAYS);
    }

    private Item findItem(String pluggyItemId) {
        return itemRepository.findByPluggyItemId(pluggyItemId)
                .orElseThrow(() -> new NotFoundException("Not Found Item"));
    }
}
