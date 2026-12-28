package com.example.financas.pluggy.service;

import ai.pluggy.client.response.Account;
import ai.pluggy.client.response.ItemResponse;
import ai.pluggy.client.response.Transaction;
import com.example.financas.config.db.SystemContext;
import com.example.financas.config.db.UserContext;
import com.example.financas.investment.service.InvestmentSyncService;
import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.pluggy.domain.dto.SaveItemDTO;
import com.example.financas.pluggy.domain.entity.AccountEntity;
import com.example.financas.pluggy.domain.entity.Item;
import com.example.financas.pluggy.domain.entity.ItemStatus;
import com.example.financas.pluggy.domain.entity.PluggyWebhookEvent;
import com.example.financas.pluggy.repository.AccountRepository;
import com.example.financas.pluggy.repository.ItemRepository;
import com.example.financas.pluggy.repository.TransactionsRepository;
import com.example.financas.user.domain.entity.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
    private final TransactionsRepository transactionsRepository;
    private final WebhookService webhookService;
    private final InvestmentSyncService investmentSyncService;
    private final Clock clock;
    private final TransactionTemplate transactionTemplate;

    /** Margem sobre a ultima sincronizacao: pega transacoes pendentes que mudaram de data. */
    static final int INCREMENTAL_MARGIN_DAYS = 30;
    /** Tamanho do lote de ids removidos por comando (a Pluggy nao documenta limite por evento). */
    static final int REMOVAL_BATCH_SIZE = 500;
    private static final Logger log = LoggerFactory.getLogger(PluggyService.class);
    private static final ZoneId SAO_PAULO = ZoneId.of("America/Sao_Paulo");

    public PluggyService(ItemRepository itemRepository, AccountRepository accountRepository,
                         TransactionsRepository transactionsRepository, WebhookService webhookService,
                         InvestmentSyncService investmentSyncService, Clock clock, PlatformTransactionManager transactionManager) {
        this.itemRepository = itemRepository;
        this.accountRepository = accountRepository;
        this.transactionsRepository = transactionsRepository;
        this.webhookService = webhookService;
        this.investmentSyncService = investmentSyncService;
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
        // Depois do commit e sem lancar: falha nos investimentos nao desfaz contas e transacoes.
        investmentSyncService.sync(data.itemId());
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
            item.setFullSyncRequired(false);
            itemRepository.save(item);
        });
    }

    /**
     * Processa um evento de webhook ja registrado (idempotencia em {@link PluggyWebhookService}), em dois passos
     * (ADR-010): o passo 1 descobre o dono do item em contexto de sistema (so o SELECT); o passo 2 processa tudo como
     * esse usuario, de modo que o RLS barre qualquer escrita em dados de outro usuario. As transacoes abrem dentro
     * dos blocos. Item desconectado ou com desconexao pendente nao e mais sincronizado (so {@code ITEM_DELETED}
     * conclui a desconexao local).
     */
    public void process(PluggyWebhookEvent event, String pluggyItemId) {
        process(event, pluggyItemId, List.of());
    }

    /** {@code transactionIds} so e usado em {@code TRANSACTIONS_DELETED}; pode ser nulo. */
    public void process(PluggyWebhookEvent event, String pluggyItemId, List<String> transactionIds) {
        record Owner(UUID id, boolean disconnected, boolean pending) {
        }
        Owner owner = SystemContext.run("pluggy:webhook-lookup",
                () -> itemRepository.findByPluggyItemId(pluggyItemId)
                        .map(i -> new Owner(i.getUser().getId(), i.getDisconnectedAt() != null,
                                i.getDisconnectPendingAt() != null)))
                .orElseThrow(() -> new NotFoundException("Not Found Item"));
        if (owner.disconnected() || (owner.pending() && event != PluggyWebhookEvent.ITEM_DELETED)) {
            return;
        }

        // Dono bloqueado: nada e sincronizado (o proximo sync apos o desbloqueio recupera o periodo). A remocao de
        // lancamentos segue: nao importa dados e nenhum sync posterior a recuperaria.
        if (event != PluggyWebhookEvent.ITEM_DELETED && event != PluggyWebhookEvent.TRANSACTIONS_DELETED
                && SystemContext.run("pluggy:webhook-lookup", () -> itemRepository.isOwnerBlocked(pluggyItemId))) {
            return;
        }

        UserContext.runAs(owner.id(), () -> {
            switch (event) {
                case ITEM_UPDATED, TRANSACTIONS_CREATED, TRANSACTIONS_UPDATED -> syncItem(pluggyItemId);
                case ITEM_ERROR -> updateStatus(pluggyItemId, ItemStatus.ERROR);
                case ITEM_CREATED, ITEM_LOGIN_SUCCEEDED -> updateStatus(pluggyItemId, ItemStatus.UPDATING);
                case ITEM_WAITING_USER_INPUT -> updateStatus(pluggyItemId, ItemStatus.WAITING_USER_INPUT);
                case ITEM_DELETED -> markDeletedByPluggy(pluggyItemId);
                case TRANSACTIONS_DELETED -> markTransactionsRemoved(pluggyItemId, transactionIds);
            }
        });
    }

    /** Marca o item como ERRO depois de uma falha no processamento assincrono (melhor esforco, como o dono). */
    public void markItemError(String pluggyItemId) {
        UUID ownerId = SystemContext.run("pluggy:webhook-lookup",
                () -> itemRepository.findByPluggyItemId(pluggyItemId).map(i -> i.getUser().getId()).orElse(null));
        if (ownerId == null) {
            return;
        }
        UserContext.runAs(ownerId, () -> updateStatus(pluggyItemId, ItemStatus.ERROR));
    }

    private void updateStatus(String pluggyItemId, ItemStatus status) {
        transactionTemplate.executeWithoutResult(s -> {
            Item item = findItem(pluggyItemId);
            item.setStatus(status);
            itemRepository.save(item);
        });
    }

    /** Pluggy removeu o item: desconecta localmente (contas inativas, historico mantido), sem chamar a Pluggy. */
    private void markDeletedByPluggy(String pluggyItemId) {
        transactionTemplate.executeWithoutResult(s -> {
            Item item = findItem(pluggyItemId);
            item.setDisconnectedAt(Instant.now(clock));
            item.setDisconnectPendingAt(null);
            itemRepository.save(item);
            List<AccountEntity> accounts = accountRepository.findByItem(item);
            accounts.forEach(a -> a.setActive(false));
            accountRepository.saveAll(accounts);
            investmentSyncService.deactivateItem(item.getId());
        });
    }

    /** Marca, sem apagar, os lancamentos que a Pluggy removeu; ids desconhecidos ou de outro item nao mudam nada. */
    private void markTransactionsRemoved(String pluggyItemId, List<String> transactionIds) {
        List<String> ids = transactionIds == null ? List.of() : transactionIds.stream()
                .filter(id -> id != null && !id.isBlank())
                .distinct()
                .toList();
        if (ids.isEmpty()) {
            log.warn("Webhook Pluggy: remocao de lancamentos sem ids, nada a fazer");
            return;
        }
        Instant removedAt = Instant.now(clock);
        Integer marked = transactionTemplate.execute(s -> {
            int total = 0;
            for (int from = 0; from < ids.size(); from += REMOVAL_BATCH_SIZE) {
                List<String> batch = ids.subList(from, Math.min(from + REMOVAL_BATCH_SIZE, ids.size()));
                total += transactionsRepository.markRemoved(pluggyItemId, batch, removedAt);
            }
            return total;
        });
        log.info("Webhook Pluggy: {} de {} lancamentos informados marcados como removidos", marked, ids.size());
    }

    /** HTTP primeiro (fora de transacao); depois contas, transacoes e status do item numa transacao so; por fim, os investimentos. */
    public void syncItem(String pluggyItemId) {
        LocalDate from = incrementalFrom(findItem(pluggyItemId));
        List<Account> accounts = webhookService.fetchAccounts(pluggyItemId);
        Map<String, List<Transaction>> transactions = webhookService.fetchTransactions(
                accounts.stream().map(Account::getId).toList(), from);

        transactionTemplate.executeWithoutResult(status -> {
            Item item = findItem(pluggyItemId);
            List<AccountEntity> saved = webhookService.saveAccounts(accounts, item);
            webhookService.saveTransactions(transactions, saved);
            item.setStatus(ItemStatus.UPDATED);
            item.setLastSyncedAt(Instant.now(clock));
            // Lista de contas vazia e resposta suspeita (ver saveAccounts): a carga completa continua pendente.
            if (!accounts.isEmpty()) {
                item.setFullSyncRequired(false);
            }
            itemRepository.save(item);
        });
        investmentSyncService.sync(pluggyItemId);
    }

    /** Data inicial da sincronizacao incremental; nula (carga completa) se o item nunca sincronizou ou precisa refazer a carga. */
    private LocalDate incrementalFrom(Item item) {
        if (item.getLastSyncedAt() == null || item.isFullSyncRequired()) {
            return null;
        }
        return item.getLastSyncedAt().atZone(SAO_PAULO).toLocalDate().minusDays(INCREMENTAL_MARGIN_DAYS);
    }

    private Item findItem(String pluggyItemId) {
        return itemRepository.findByPluggyItemId(pluggyItemId)
                .orElseThrow(() -> new NotFoundException("Not Found Item"));
    }
}
