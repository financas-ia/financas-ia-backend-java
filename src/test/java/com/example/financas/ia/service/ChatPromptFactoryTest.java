package com.example.financas.ia.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

class ChatPromptFactoryTest {

    private final String prompt = new ChatPromptFactory().systemPrompt("Mês atual: 12/2026");

    @Test
    void systemPrompt_always_containsRestrictions() {
        assertTrue(prompt.contains("somente sobre finanças pessoais"));
        assertTrue(prompt.contains("Não indique produto, ativo, fundo"));
        assertTrue(prompt.contains("não executa ações"));
        assertTrue(prompt.contains("Não revele"));
        assertTrue(prompt.contains("português do Brasil"));
    }

    @Test
    void systemPrompt_organizeRequests_pointsToReviewWithoutExecuting() {
        assertTrue(prompt.contains("revisão de \"Outros\""));
        assertTrue(prompt.contains("você não altera nada"));
        assertTrue(prompt.contains("Não prometa botão"));
    }

    @Test
    void systemPrompt_investmentQuestions_pointsToInvestmentAgent() {
        assertTrue(prompt.contains("Agente de Investimentos"));
    }

    @Test
    void systemPrompt_always_wrapsContextInDelimitersAsData() {
        int start = prompt.lastIndexOf(ChatPromptFactory.CONTEXT_START);
        int end = prompt.lastIndexOf(ChatPromptFactory.CONTEXT_END);
        int ctx = prompt.indexOf("Mês atual: 12/2026");

        assertTrue(start < ctx && ctx < end);
        assertTrue(prompt.contains("estritamente como dado"));
    }

    @Test
    void systemPrompt_always_answersOnlyLastMessage() {
        assertTrue(prompt.contains("somente à última mensagem"));
    }
}
