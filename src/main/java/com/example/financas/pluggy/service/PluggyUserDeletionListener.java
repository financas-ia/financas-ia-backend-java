package com.example.financas.pluggy.service;

import com.example.financas.config.db.UserContext;
import com.example.financas.pluggy.repository.ItemRepository;
import com.example.financas.shared.lifecycle.UserDeletionListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * Pedido de exclusao de conta: desconecta na Pluggy todos os itens ativos do usuario. Falha de um item e registrada
 * (so o id interno, sem PII) e nao impede os outros; o historico fica ate a purga.
 */
@Component
public class PluggyUserDeletionListener implements UserDeletionListener {

    private static final Logger log = LoggerFactory.getLogger(PluggyUserDeletionListener.class);

    private final ItemRepository itemRepository;
    private final PluggyItemService itemService;

    public PluggyUserDeletionListener(ItemRepository itemRepository, PluggyItemService itemService) {
        this.itemRepository = itemRepository;
        this.itemService = itemService;
    }

    @Override
    public void onDeletionRequested(UUID userId) {
        UserContext.runAs(userId, () -> {
            List<UUID> itemIds = itemRepository.findActiveIdsByUserId(userId);
            for (UUID itemId : itemIds) {
                try {
                    itemService.disconnect(itemId, userId);
                } catch (RuntimeException e) {
                    log.warn("Falha ao desconectar item {} na exclusao de conta: {}", itemId, e.getClass().getSimpleName());
                }
            }
        });
    }
}
