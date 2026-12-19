package com.example.financas.pluggy.service;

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
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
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

    @Transactional(rollbackFor = Exception.class)
    public void startAccount(SaveItemDTO data, User user) throws IOException {
        Item item = this.webhookService.saveItem(data, user);

        List<AccountEntity> savedAccountEntities = this.webhookService.saveAccount(data.itemId(), item);

        this.webhookService.saveTransactions(item.getPluggyItemId(), item, savedAccountEntities);
    }

    /**
     * Webhook publico (sem usuario logado), em dois passos (ADR-010): o passo 1 descobre o dono do item em contexto
     * de sistema (so o SELECT); o passo 2 processa tudo como esse usuario, de modo que o RLS barre qualquer
     * escrita em dados de outro usuario. As transacoes abrem dentro dos blocos.
     */
    public void update(WebhookEventPayload payload) throws IOException {
        String pluggyItemId = payload.getItemId();

        UUID ownerId = SystemContext.run("pluggy:webhook-lookup",
                () -> itemRepository.findByPluggyItemId(pluggyItemId).map(i -> i.getUser().getId()))
                .orElseThrow(() -> new NotFoundException("Not Found Item"));

        try {
            UserContext.runAs(ownerId, () -> transactionTemplate.executeWithoutResult(status -> {
                Item item = itemRepository.findByPluggyItemId(pluggyItemId)
                        .orElseThrow(() -> new NotFoundException("Not Found Item"));
                try {
                    processEvent(payload, item);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }));
        } catch (UncheckedIOException e) {
            throw e.getCause();
        }
    }

    private void processEvent(WebhookEventPayload payload, Item item) throws IOException {
        if (WebhookEventType.ITEM_UPDATED.equals(payload.getEvent())) {
            this.webhookService.updateAccount(payload.getItemId(), item);
            this.webhookService.updateTransicional(payload.getItemId(), item);

            item.setStatus("UPDATED");
            itemRepository.save(item);
        } else if (WebhookEventType.ITEM_ERROR.equals(payload.getEvent())) {
            item.setStatus("ERROR");
            itemRepository.save(item);
        }
    }
}
