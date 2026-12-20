package com.example.financas.pluggy.service;

import com.example.financas.config.db.SystemContext;
import com.example.financas.pluggy.repository.ItemRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * Nova tentativa automatica das desconexoes pendentes (falha na Pluggy durante a exclusao de conta). Roda em contexto
 * de sistema, um item por vez (HTTP fora de transacao; as transacoes abrem dentro de {@link PluggyItemService}).
 * Falha de um item nao impede os outros; o log traz so o id interno.
 */
@Component
public class PluggyDisconnectRetryJob {

    private static final Logger log = LoggerFactory.getLogger(PluggyDisconnectRetryJob.class);

    static final String REASON = "job:pluggy-disconnect-retry";
    static final int BATCH_SIZE = 100;

    private final ItemRepository itemRepository;
    private final PluggyItemService itemService;
    private final int maxAttempts;

    public PluggyDisconnectRetryJob(ItemRepository itemRepository, PluggyItemService itemService,
                                    @Value("${pluggy.disconnect-retry.max-attempts:5}") int maxAttempts) {
        this.itemRepository = itemRepository;
        this.itemService = itemService;
        this.maxAttempts = maxAttempts;
    }

    @Scheduled(cron = "${pluggy.disconnect-retry.cron:0 */15 * * * *}", zone = "America/Sao_Paulo")
    public void run() {
        List<UUID> ids = SystemContext.run(REASON,
                () -> itemRepository.findPendingDisconnectIds(maxAttempts, PageRequest.of(0, BATCH_SIZE)));
        for (UUID id : ids) {
            try {
                SystemContext.run(REASON, () -> itemService.retryPendingDisconnect(id, maxAttempts));
            } catch (RuntimeException e) {
                log.error("Pluggy: falha inesperada ao retentar desconexao do item {} ({})", id, e.getClass().getSimpleName());
            }
        }
        if (!ids.isEmpty()) {
            log.info("Pluggy: {} desconexoes pendentes processadas", ids.size());
        }
    }
}
