package com.example.financas.ia.service;

import com.example.financas.ia.config.AiProperties;
import com.example.financas.ia.ratelimit.AiRateLimiter;
import com.example.financas.shared.exception.dto.BadRequestException;
import com.example.financas.user.domain.entity.User;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Chat com contexto financeiro anonimizado. Nao e transacional: o contexto e lido numa transacao
 * propria e fechada ({@link FinancialContextBuilder}) e so depois o Gemini e chamado, em outra thread.
 *
 * <p>Memoria: o {@code conversationId} e derivado do usuario autenticado. O advisor de memoria grava a
 * mensagem do usuario antes da chamada e a resposta do assistente so apos o sucesso; em erro/timeout fica
 * apenas a mensagem do usuario (sem resposta). Se a chamada cancelada por timeout ainda concluir no
 * provedor, o advisor pode gravar a resposta tardiamente (nao tratado).
 */
@Service
public class ChatService {

    private static final String BUCKET = "chat";

    private final ChatClient chatClient;
    private final AiProperties properties;
    private final AiRateLimiter rateLimiter;
    private final AiCallExecutor callExecutor;
    private final FinancialContextBuilder contextBuilder;
    private final ChatPromptFactory promptFactory;
    private final ChatMemory chatMemory;

    public ChatService(ChatClient chatClient,
                       AiProperties properties,
                       AiRateLimiter rateLimiter,
                       AiCallExecutor callExecutor,
                       FinancialContextBuilder contextBuilder,
                       ChatPromptFactory promptFactory,
                       ChatMemory chatMemory) {
        this.chatClient = chatClient;
        this.properties = properties;
        this.rateLimiter = rateLimiter;
        this.callExecutor = callExecutor;
        this.contextBuilder = contextBuilder;
        this.promptFactory = promptFactory;
        this.chatMemory = chatMemory;
    }

    public static String conversationId(User user) {
        return conversationId(user.getId());
    }

    public static String conversationId(java.util.UUID userId) {
        return "user:" + userId;
    }

    /** Apaga a memoria do chat do proprio usuario; idempotente (sem historico nao faz nada). */
    public void clearHistory(User user) {
        this.chatMemory.clear(conversationId(user));
    }

    public String chat(String message, User user) {
        AiProperties.Chat config = this.properties.chat();
        this.rateLimiter.check(user.getId(), BUCKET, config.rateLimit().max(), config.rateLimit().window());

        if (message == null || message.isBlank()) {
            throw new BadRequestException("A mensagem é obrigatória");
        }
        if (message.length() > config.maxInputChars()) {
            throw new BadRequestException("A mensagem excede o tamanho máximo de " + config.maxInputChars() + " caracteres");
        }

        String context = this.contextBuilder.build(user.getId());
        Prompt prompt = new Prompt(
                List.of(new SystemMessage(this.promptFactory.systemPrompt(context)), new UserMessage(message)),
                ChatOptions.builder().maxTokens(config.maxOutputTokens()).build());
        String conversationId = conversationId(user);

        // roda em outra thread, sem transacao/SecurityContext: so o ChatClient aqui dentro
        return this.callExecutor.call("chat", () -> {
            String reply = this.chatClient.prompt(prompt)
                    .advisors(a -> a.param(ChatMemory.CONVERSATION_ID, conversationId))
                    .call()
                    .content();
            return reply == null || reply.isBlank() ? null : reply;
        });
    }
}
