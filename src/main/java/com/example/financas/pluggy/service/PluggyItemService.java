package com.example.financas.pluggy.service;

import ai.pluggy.client.PluggyClient;
import ai.pluggy.client.request.CreateConnectTokenRequest;
import ai.pluggy.client.request.Options;
import ai.pluggy.client.response.ConnectTokenResponse;
import com.example.financas.pluggy.domain.dto.ItemResponseDTO;
import com.example.financas.pluggy.domain.entity.AccountEntity;
import com.example.financas.pluggy.domain.entity.Item;
import com.example.financas.pluggy.repository.AccountRepository;
import com.example.financas.pluggy.repository.ItemRepository;
import com.example.financas.shared.exception.ConflictException;
import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.shared.exception.TooManyRequestsException;
import com.example.financas.user.domain.entity.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Gestao das conexoes (itens) do usuario: listar, desconectar, reconectar e sincronizar manualmente. So o dono
 * acessa; item de outro usuario e inexistente (404). Chamadas HTTP na Pluggy ficam fora de transacao.
 */
@Service
public class PluggyItemService {

    private static final Logger log = LoggerFactory.getLogger(PluggyItemService.class);

    private final ItemRepository itemRepository;
    private final AccountRepository accountRepository;
    private final PluggyClient pluggyClient;
    private final PluggyService pluggyService;
    private final Clock clock;
    private final TransactionTemplate transactionTemplate;
    private final String webhookUrl;
    private final String webhookSecret;
    private final Duration syncMinInterval;

    public PluggyItemService(ItemRepository itemRepository, AccountRepository accountRepository,
                             PluggyClient pluggyClient, PluggyService pluggyService, Clock clock,
                             PlatformTransactionManager transactionManager,
                             @Value("${pluggy.webhook.url:}") String webhookUrl,
                             @Value("${pluggy.webhook.secret:}") String webhookSecret,
                             @Value("${pluggy.sync.min-interval:PT5M}") Duration syncMinInterval) {
        this.itemRepository = itemRepository;
        this.accountRepository = accountRepository;
        this.pluggyClient = pluggyClient;
        this.pluggyService = pluggyService;
        this.clock = clock;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.webhookUrl = webhookUrl;
        this.webhookSecret = webhookSecret;
        this.syncMinInterval = syncMinInterval;
    }

    public Page<ItemResponseDTO> list(User user, Pageable pageable) {
        return transactionTemplate.execute(status ->
                itemRepository.findByUserId(user.getId(), pageable).map(ItemResponseDTO::new));
    }

    /**
     * Desconecta: DELETE na Pluggy (404 da Pluggy conta como sucesso) e, so depois, marca o item como desconectado e
     * inativa as contas; o historico de transacoes e mantido. Erro da Pluggy: 502 sem alterar nada. Idempotente.
     */
    public void disconnect(UUID itemId, UUID userId) {
        Item item = findOwned(itemId, userId);
        if (item.getDisconnectedAt() != null) {
            return;
        }
        try {
            PluggyCalls.execute(pluggyClient.service().deleteItem(item.getPluggyItemId()),
                    "deleteItem", "Item nao encontrado na Pluggy");
        } catch (NotFoundException alreadyGone) {
            log.info("Pluggy: item ja inexistente na Pluggy, concluindo desconexao local");
        }
        transactionTemplate.executeWithoutResult(status -> {
            Item current = itemRepository.findByIdAndUserId(itemId, userId)
                    .orElseThrow(() -> new NotFoundException("Item nao encontrado"));
            current.setDisconnectedAt(Instant.now(clock));
            itemRepository.save(current);
            List<AccountEntity> accounts = accountRepository.findByItem(current);
            accounts.forEach(a -> a.setActive(false));
            accountRepository.saveAll(accounts);
        });
    }

    /** Connect token de atualizacao do item (o widget reabre a conexao existente). */
    public ConnectTokenResponse reconnectToken(UUID itemId, User user) {
        Item item = findOwned(itemId, user.getId());
        if (item.getDisconnectedAt() != null) {
            // O item ja foi apagado na Pluggy: reconectar exige uma conexao nova (connect-token + save-item).
            throw new ConflictException("Item desconectado");
        }
        String webhook = (webhookUrl == null || webhookUrl.isBlank())
                ? null
                : webhookUrl + "?token=" + URLEncoder.encode(webhookSecret, StandardCharsets.UTF_8);
        CreateConnectTokenRequest request = CreateConnectTokenRequest.builder()
                .itemId(item.getPluggyItemId())
                .options(Options.builder().webhookUrl(webhook).clientUserId(user.getId().toString()).build())
                .build();
        return PluggyCalls.execute(pluggyClient.service().createConnectToken(request), "createConnectToken");
    }

    /** Sincronizacao manual, no maximo uma por intervalo por item (429 com Retry-After). */
    public ItemResponseDTO sync(UUID itemId, UUID userId) {
        Item item = findOwned(itemId, userId);
        if (item.getDisconnectedAt() != null) {
            throw new ConflictException("Item desconectado");
        }
        Instant last = item.getLastSyncedAt();
        if (last != null) {
            Instant next = last.plus(syncMinInterval);
            Instant now = Instant.now(clock);
            if (now.isBefore(next)) {
                long wait = Math.max(1, Duration.between(now, next).toSeconds() + 1);
                throw new TooManyRequestsException("Sincronizacao recente; tente novamente em instantes", wait);
            }
        }
        pluggyService.syncItem(item.getPluggyItemId());
        return new ItemResponseDTO(findOwned(itemId, userId));
    }

    private Item findOwned(UUID itemId, UUID userId) {
        return itemRepository.findByIdAndUserId(itemId, userId)
                .orElseThrow(() -> new NotFoundException("Item nao encontrado"));
    }
}
