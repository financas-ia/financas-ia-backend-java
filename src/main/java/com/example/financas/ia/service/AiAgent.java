package com.example.financas.ia.service;

import java.util.UUID;

/**
 * Agentes de chat da plataforma. Cada um tem memoria, limite de uso e metrica proprios; a purga da conta percorre todos
 * os valores (ver {@link IaUserDataEraser}). O prefixo da memoria nunca muda depois de publicado: mudar orfana o historico.
 */
public enum AiAgent {

    ACCOUNTS("user:", "chat"),
    INVESTMENTS("invest:", "investment-chat");

    private final String memoryPrefix;
    private final String operation;

    AiAgent(String memoryPrefix, String operation) {
        this.memoryPrefix = memoryPrefix;
        this.operation = operation;
    }

    /** Chave da memoria, derivada so do usuario autenticado (nunca vem do cliente). */
    public String conversationId(UUID userId) {
        return this.memoryPrefix + userId;
    }

    /** Bucket do limite de uso e tag {@code operation} da metrica {@code ai.call}. */
    public String operation() {
        return this.operation;
    }
}
