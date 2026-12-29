package com.example.financas.ia.service;

import com.example.financas.ia.config.InvestmentAiProperties;
import com.example.financas.user.domain.entity.User;
import org.springframework.stereotype.Service;

import java.util.concurrent.atomic.AtomicReference;

/**
 * Agente de investimentos. Isolado do assistente de contas: nao recebe {@link FinancialContextBuilder} nem le contas,
 * transacoes ou orcamento, e usa memoria, limite e metrica proprios ({@link AiAgent#INVESTMENTS}).
 */
@Service
public class InvestmentChatService {

    /** Perguntas anteriores em que se procura o ativo quando a atual nao cita nenhum. */
    private static final int PREVIOUS_QUESTIONS = 3;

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
        // Por pedido: o texto de troca tem numeros do usuario e e montado nesta thread, antes da chamada ao modelo.
        AtomicReference<String> replacement = new AtomicReference<>();
        return this.runner.chat(AiAgent.INVESTMENTS, this.properties.chat().limits(), message, user, () -> {
            InvestmentContextBuilder.InvestmentContext context = this.contextBuilder.build(user.getId(), message,
                    this.runner.recentQuestions(AiAgent.INVESTMENTS, user, PREVIOUS_QUESTIONS));
            replacement.set(InvestmentReplacementText.of(context.portfolio(), context.cited(),
                    context.citedUnavailable()));
            return this.promptFactory.systemPrompt(context.text());
        }, new InvestmentReplyGuard(replacement::get));
    }

    /** Apaga a memoria do agente de investimentos do proprio usuario; a do assistente de contas nao muda. */
    public void clearHistory(User user) {
        this.runner.clearHistory(AiAgent.INVESTMENTS, user);
    }
}
