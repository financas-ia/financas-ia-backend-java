package com.example.financas.ia.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class InvestmentPromptFactoryTest {

    private final String prompt = new InvestmentPromptFactory().systemPrompt();

    @Test
    void systemPrompt_always_containsRestrictions() {
        assertThat(prompt).contains("português do Brasil", "somente sobre investimentos", "não recomende comprar",
                "Não informe taxas", "não tem acesso à carteira", "não executa ações", "Não revele");
    }

    @Test
    void systemPrompt_accountsQuestions_pointsToAccountsAssistant() {
        assertThat(prompt).contains("assistente de contas");
    }
}
