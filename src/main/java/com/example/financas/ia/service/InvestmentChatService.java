package com.example.financas.ia.service;

import com.example.financas.ia.config.InvestmentAiProperties;
import com.example.financas.user.domain.entity.User;
import org.springframework.stereotype.Service;

/**
 * Agente de investimentos. Isolado do assistente de contas: nao recebe {@link FinancialContextBuilder} nem le contas,
 * transacoes ou orcamento, e usa memoria, limite e metrica proprios ({@link AiAgent#INVESTMENTS}).
 */
@Service
public class InvestmentChatService {

    private static final InvestmentReplyGuard REPLY_GUARD = new InvestmentReplyGuard();

    private final AgentChatRunner runner;
    private final InvestmentAiProperties properties;
    private final InvestmentContextBuilder contextBuilder;
    private final InvestmentPromptFactory promptFactory;

    public InvestmentChatService(AgentChatRunner runner, InvestmentAiProperties properties,
                                 InvestmentContextBuilder contextBuilder, InvestmentPromptFactory promptFactory) {
        this.runner = runner;
        this.properties = properties;
        this.contextBuilder = contextBuilder;
        this.promptFactory = promptFactory;
    }

    public String chat(String message, User user) {
        return this.runner.chat(AiAgent.INVESTMENTS, this.properties.chat().limits(), message, user,
                () -> this.promptFactory.systemPrompt(this.contextBuilder.build(user.getId())), REPLY_GUARD);
    }

    /** Apaga a memoria do agente de investimentos do proprio usuario; a do assistente de contas nao muda. */
    public void clearHistory(User user) {
        this.runner.clearHistory(AiAgent.INVESTMENTS, user);
    }
}
