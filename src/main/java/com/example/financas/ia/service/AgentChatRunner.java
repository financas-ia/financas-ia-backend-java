package com.example.financas.ia.service;

import com.example.financas.ia.config.AiProperties;
import com.example.financas.ia.ratelimit.AiRateLimiter;
import com.example.financas.shared.exception.dto.BadRequestException;
import com.example.financas.user.domain.entity.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.api.Advisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.function.Supplier;

/**
 * Mecanica comum aos agentes de chat: limite de uso, validacao da mensagem e chamada ao modelo. Nao conhece dado
 * financeiro nem regra de dominio: cada agente entrega o proprio system prompt.
 *
 * <p>Memoria: o {@code conversationId} e derivado do agente e do usuario autenticado. O advisor de memoria grava a
 * mensagem do usuario antes da chamada e a resposta do assistente so apos o sucesso; em erro/timeout fica
 * apenas a mensagem do usuario (sem resposta), que nao volta ao modelo nas proximas perguntas
 * (ver {@code AnsweredTurnsChatMemory}). Se a chamada cancelada por timeout ainda concluir no
 * provedor, o advisor pode gravar a resposta tardiamente (nao tratado).
 */
@Component
public class AgentChatRunner {

    private static final Logger log = LoggerFactory.getLogger(AgentChatRunner.class);

    private final ChatClient chatClient;
    private final AiRateLimiter rateLimiter;
    private final AiCallExecutor callExecutor;
    private final ChatMemory chatMemory;

    public AgentChatRunner(ChatClient chatClient, AiRateLimiter rateLimiter, AiCallExecutor callExecutor,
                           ChatMemory chatMemory) {
        this.chatClient = chatClient;
        this.rateLimiter = rateLimiter;
        this.callExecutor = callExecutor;
        this.chatMemory = chatMemory;
    }

    /**
     * @param systemPrompt avaliado so depois do limite de uso e da validacao, na thread do chamador
     * @param advisors     filtros proprios do agente; com ordem maior que a da memoria, agem antes de a resposta ser gravada
     */
    public String chat(AiAgent agent, AiProperties.Chat limits, String message, User user, Supplier<String> systemPrompt,
                       Advisor... advisors) {
        this.rateLimiter.check(user.getId(), agent.operation(), limits.rateLimit().max(), limits.rateLimit().window());

        if (message == null || message.isBlank()) {
            throw new BadRequestException("A mensagem é obrigatória");
        }
        if (message.length() > limits.maxInputChars()) {
            throw new BadRequestException("A mensagem excede o tamanho máximo de " + limits.maxInputChars() + " caracteres");
        }

        Prompt prompt = new Prompt(
                List.of(new SystemMessage(systemPrompt.get()), new UserMessage(message)),
                ChatOptions.builder().maxTokens(limits.maxOutputTokens()).build());
        String conversationId = agent.conversationId(user.getId());

        // roda em outra thread, sem transacao/SecurityContext: so o ChatClient aqui dentro
        return this.callExecutor.call(agent.operation(), () -> {
            String reply = this.chatClient.prompt(prompt)
                    .advisors(a -> {
                        a.param(ChatMemory.CONVERSATION_ID, conversationId);
                        a.advisors(advisors);
                    })
                    .call()
                    .content();
            return reply == null || reply.isBlank() ? null : reply;
        });
    }

    /**
     * Ultimas perguntas do usuario na memoria deste agente, da mais antiga para a mais recente. Falha de leitura vale como
     * "sem pergunta anterior": nao derruba a conversa.
     */
    public List<String> recentQuestions(AiAgent agent, User user, int limit) {
        try {
            List<String> questions = this.chatMemory.get(agent.conversationId(user.getId())).stream()
                    .filter(m -> m.getMessageType() == MessageType.USER && m.getText() != null)
                    .map(Message::getText).toList();
            return questions.subList(Math.max(0, questions.size() - limit), questions.size());
        } catch (RuntimeException e) {
            log.warn("Memoria do agente nao lida: {}", e.getClass().getSimpleName());
            return List.of();
        }
    }

    /** Apaga a memoria do usuario so neste agente; idempotente (sem historico nao faz nada). */
    public void clearHistory(AiAgent agent, User user) {
        this.chatMemory.clear(agent.conversationId(user.getId()));
    }
}
