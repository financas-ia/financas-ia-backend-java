package com.example.financas.ia.config;

import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * Memoria vista pelo modelo: sem as perguntas que ficaram sem resposta. O advisor grava a pergunta antes da chamada; se ela
 * falha (erro ou timeout), a pergunta sobra no historico e o modelo a responderia junto com a seguinte.
 * So a leitura e filtrada, entao vale tambem para conversas ja gravadas.
 */
class AnsweredTurnsChatMemory implements ChatMemory {

    private final ChatMemory delegate;

    AnsweredTurnsChatMemory(ChatMemory delegate) {
        this.delegate = delegate;
    }

    @Override
    public void add(String conversationId, List<Message> messages) {
        this.delegate.add(conversationId, messages);
    }

    @Override
    public List<Message> get(String conversationId) {
        List<Message> history = this.delegate.get(conversationId).stream().filter(m -> !isBlankReply(m)).toList();
        List<Message> answered = new ArrayList<>(history.size());
        for (int i = 0; i < history.size(); i++) {
            boolean question = history.get(i).getMessageType() == MessageType.USER;
            boolean hasReply = i + 1 < history.size() && history.get(i + 1).getMessageType() == MessageType.ASSISTANT;
            if (!question || hasReply) {
                answered.add(history.get(i));
            }
        }
        return answered;
    }

    /** Resposta vazia do provedor: o usuario recebeu 503, entao a pergunta conta como nao respondida. */
    private static boolean isBlankReply(Message message) {
        return message instanceof AssistantMessage reply && !reply.hasToolCalls() && !StringUtils.hasText(reply.getText());
    }

    @Override
    public void clear(String conversationId) {
        this.delegate.clear(conversationId);
    }
}
