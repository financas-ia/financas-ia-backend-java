package com.example.financas.ia.service;

import com.example.financas.ia.config.AiProperties;
import com.example.financas.user.domain.entity.User;
import org.springframework.stereotype.Service;

/**
 * Assistente de contas: chat com contexto financeiro anonimizado. Nao e transacional: o contexto e lido numa transacao
 * propria e fechada ({@link FinancialContextBuilder}) e so depois o Gemini e chamado ({@link AgentChatRunner}).
 */
@Service
public class ChatService {

    private final AgentChatRunner runner;
    private final AiProperties properties;
    private final FinancialContextBuilder contextBuilder;
    private final ChatPromptFactory promptFactory;

    public ChatService(AgentChatRunner runner, AiProperties properties, FinancialContextBuilder contextBuilder,
                       ChatPromptFactory promptFactory) {
        this.runner = runner;
        this.properties = properties;
        this.contextBuilder = contextBuilder;
        this.promptFactory = promptFactory;
    }

    public String chat(String message, User user) {
        return this.runner.chat(AiAgent.ACCOUNTS, this.properties.chat(), message, user,
                () -> this.promptFactory.systemPrompt(this.contextBuilder.build(user.getId())));
    }

    /** Apaga a memoria do assistente de contas do proprio usuario; a do agente de investimentos nao muda. */
    public void clearHistory(User user) {
        this.runner.clearHistory(AiAgent.ACCOUNTS, user);
    }
}
