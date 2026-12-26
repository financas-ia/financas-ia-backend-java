package com.example.financas.ia.service;

import com.example.financas.ia.repository.IaRepository;
import com.example.financas.shared.lifecycle.UserDataEraser;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Purga dos dados de IA do usuario, dentro da transacao do job (contexto de sistema): apaga {@code tb_ia} e a memoria
 * de todos os agentes ({@link AiAgent}) no Redis. Idempotente: sem dados, nao faz nada. Falha do Redis propaga a excecao, a purga do usuario e
 * desfeita e refeita no ciclo seguinte. A memoria so e apagada na purga (e pelo {@code DELETE} do chat de cada agente), nao no pedido
 * de exclusao. Tabelas futuras de IA (insights, cache de categorizacao) sao cobertas aqui ou em erasers proprios.
 */
@Component
public class IaUserDataEraser implements UserDataEraser {

    private final IaRepository iaRepository;
    private final ChatMemory chatMemory;

    public IaUserDataEraser(IaRepository iaRepository, ChatMemory chatMemory) {
        this.iaRepository = iaRepository;
        this.chatMemory = chatMemory;
    }

    @Override
    public void erase(UUID userId) {
        iaRepository.deleteByUserId(userId);
        for (AiAgent agent : AiAgent.values()) {
            chatMemory.clear(agent.conversationId(userId));
        }
    }
}
