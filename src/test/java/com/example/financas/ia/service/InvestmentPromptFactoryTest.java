package com.example.financas.ia.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class InvestmentPromptFactoryTest {

    private final String prompt = new InvestmentPromptFactory().systemPrompt("Carteira: vazia");

    @Test
    void systemPrompt_always_containsRestrictions() {
        assertThat(prompt).contains("português do Brasil", "somente sobre investimentos", "Não recomende comprar", "Analisar minha carteira",
                "Não informe taxas", "não invente valores", "não executa ações", "Não revele");
    }

    @Test
    void systemPrompt_always_forbidsPraiseAndCriticism() {
        assertThat(prompt).contains("Não elogie, não critique e não compare como melhor ou pior", "Descreva características e riscos");
    }

    @Test
    void systemPrompt_accountsQuestions_pointsToAccountsAssistant() {
        assertThat(prompt).contains("assistente de contas");
    }

    @Test
    void systemPrompt_always_answersOnlyLastMessage() {
        assertThat(prompt).contains("somente à última mensagem");
    }
}
