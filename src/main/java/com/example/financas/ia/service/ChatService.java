package com.example.financas.ia.service;

import com.example.financas.category.domain.entity.Category;
import com.example.financas.ia.config.AiProperties;
import com.example.financas.ia.domain.dto.ChatActionDTO;
import com.example.financas.ia.domain.dto.ChatResponseDTO;
import com.example.financas.pluggy.repository.TransactionsRepository;
import com.example.financas.user.domain.entity.User;
import org.springframework.stereotype.Service;

import java.util.concurrent.atomic.AtomicLong;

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
    private final TransactionsRepository transactionsRepository;

    public ChatService(AgentChatRunner runner, AiProperties properties, FinancialContextBuilder contextBuilder,
                       ChatPromptFactory promptFactory, TransactionsRepository transactionsRepository) {
        this.runner = runner;
        this.properties = properties;
        this.contextBuilder = contextBuilder;
        this.promptFactory = promptFactory;
        this.transactionsRepository = transactionsRepository;
    }

    /**
     * A acao de revisao depende so da mensagem do usuario e da contagem no banco, nunca do texto do modelo. Nada e
     * gravado. A contagem roda no fornecedor do prompt: depois do limite de uso e da validacao, antes do Gemini.
     */
    public ChatResponseDTO chat(String message, User user) {
        AtomicLong reviewable = new AtomicLong();
        String reply = this.runner.chat(AiAgent.ACCOUNTS, this.properties.chat(), message, user, () -> {
            String context = this.contextBuilder.build(user.getId());
            if (ReviewRequestDetector.asksToReview(message)) {
                reviewable.set(this.transactionsRepository.countCategorizationCandidates(user.getId(),
                        Category.OTHERS_ID));
                context += "Transações importadas em \"Outros\" disponíveis para revisão: " + reviewable.get() + "\n";
            }
            return this.promptFactory.systemPrompt(context);
        });
        ChatActionDTO action = reviewable.get() > 0 ? ChatActionDTO.reviewUncategorized(reviewable.get()) : null;
        return new ChatResponseDTO(reply, action);
    }

    /** Apaga a memoria do assistente de contas do proprio usuario; a do agente de investimentos nao muda. */
    public void clearHistory(User user) {
        this.runner.clearHistory(AiAgent.ACCOUNTS, user);
    }
}
